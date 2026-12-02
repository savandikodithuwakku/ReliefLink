package com.relieflink.web;

import com.relieflink.member1_resident.IntakeService;
import com.relieflink.member1_resident.Message;
import com.relieflink.member1_resident.ResidentHandler;
import com.relieflink.member1_resident.TcpRequestServer;
import com.relieflink.member2_rescue.DispatchService;
import com.relieflink.member2_rescue.RescueHandler;
import com.relieflink.member2_rescue.UdpAlertService;
import com.relieflink.member3_coordinator.AuthService;
import com.relieflink.member3_coordinator.CoordinationService;
import com.relieflink.member3_coordinator.CoordinatorHandler;
import com.relieflink.member3_coordinator.SecureCoordinatorServer;
import com.relieflink.member4_inventory.FulfillmentService;
import com.relieflink.member4_inventory.InventoryHandler;
import com.relieflink.member4_inventory.InventoryService;
import com.relieflink.member5_livehub.EventHub;
import com.relieflink.shared.Notifier;
import com.relieflink.shared.Protocol;
import com.relieflink.shared.ReliefException;
import com.relieflink.shared.ReliefState;
import com.relieflink.shared.RequestProcessor;
import com.relieflink.shared.Session;
import java.io.Closeable;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Reuses the original domain handlers and services behind the web API. */
public class ReliefWebEngine implements AutoCloseable {

    private final ReliefState state;
    private final RequestProcessor processor;
    private final FulfillmentService fulfillment;
    private final SseEventBus eventBus;
    private final String gatewayKey;
    private final ExecutorService socketWorkers;
    private final SocketRequestGateway tcpGateway;
    private final SecureCoordinatorGateway tlsGateway;
    private final TcpRequestServer tcpServer;
    private final SecureCoordinatorServer tlsServer;
    private final UdpAlertService udpService;
    private final EventHub nioEventHub;
    private final NioSseBridge nioSseBridge;

    public ReliefWebEngine(SseEventBus eventBus) throws Exception {
        this(eventBus, new NetworkingProperties());
    }

    public ReliefWebEngine(SseEventBus eventBus, NetworkingProperties networkSettings) throws Exception {
        this.eventBus = eventBus;
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        gatewayKey = Base64.getUrlEncoder().withoutPadding().encodeToString(key);
        socketWorkers = Executors.newFixedThreadPool(64, task -> {
            Thread thread = new Thread(task, "relieflink-socket-client");
            thread.setDaemon(true);
            return thread;
        });

        AtomicReference<EventHub> hubReference = new AtomicReference<>();
        AtomicReference<UdpAlertService> udpReference = new AtomicReference<>();
        Notifier notifier = new Notifier() {
            @Override
            public void entityChanged(String topic, Message entity) {
                EventHub hub = hubReference.get();
                if (hub != null) {
                    hub.publish(EventHub.event(topic, entity));
                }
            }

            @Override
            public void alert(String group, String targetId, String alertType, String text, Message details) {
                UdpAlertService udp = udpReference.get();
                if (udp == null) {
                    throw new IllegalStateException("UDP alert service is not initialized");
                }
                udp.sendAlert(group, targetId, alertType, text, details);
            }
        };

        InventoryService inventory = new InventoryService(notifier);
        state = new ReliefState(inventory, notifier);
        state.seedDemoData();
        IntakeService intake = new IntakeService(state);
        DispatchService dispatch = new DispatchService(state);
        CoordinationService coordination = new CoordinationService(state);
        fulfillment = new FulfillmentService(state, 4);
        AuthService auth = new AuthService();

        processor = new RequestProcessor(System.out::println,
                new ResidentHandler(intake, System.out::println),
                new RescueHandler(dispatch, System.out::println),
                new CoordinatorHandler(coordination, auth, System.out::println),
                new InventoryHandler(state, fulfillment, System.out::println));

        List<Closeable> started = new ArrayList<>();
        EventHub eventHub = null;
        UdpAlertService udp = null;
        TcpRequestServer tcp = null;
        SecureCoordinatorServer tls = null;
        NioSseBridge bridge = null;
        try {
            eventHub = new EventHub(networkSettings.getNioHost(), networkSettings.getNioPort(),
                    this::snapshotNioMessages, gatewayKey, System.out::println);
            hubReference.set(eventHub);
            eventHub.start();
            started.add(eventHub);

            udp = new UdpAlertService(networkSettings.getUdpHost(), networkSettings.getUdpTargetHost(),
                    networkSettings.getUdpPort(), networkSettings.getUdpDropRate(),
                    gatewayKey,
                    alert -> eventHubRef(hubReference).publish(EventHub.event(Protocol.TOPIC_ALERTS, alert)),
                    System.out::println);
            udpReference.set(udp);
            udp.start();
            started.add(udp);

            bridge = new NioSseBridge(networkSettings.getNioGatewayHost(), eventHub.port(), gatewayKey,
                    event -> this.eventBus.publish(MessageMaps.eventMap(event)), System.out::println);
            bridge.start();

            tcp = new TcpRequestServer(networkSettings.getTcpHost(), networkSettings.getTcpPort(),
                    socketWorkers, processor, gatewayKey, System.out::println);
            tcp.start();
            started.add(tcp);

            tls = new SecureCoordinatorServer(networkSettings.getTlsHost(), networkSettings.getTlsPort(),
                    networkSettings.getTlsKeyStore(), networkSettings.getTlsStorePassword(),
                    socketWorkers, processor, gatewayKey, System.out::println);
            tls.start();
            started.add(tls);
            tcpGateway = new SocketRequestGateway(networkSettings.getTcpGatewayHost(), tcp.port(), gatewayKey);
            tlsGateway = new SecureCoordinatorGateway(networkSettings.getTlsGatewayHost(), tls.port(),
                    networkSettings.getTlsTrustStore(), networkSettings.getTlsStorePassword(), gatewayKey);
        } catch (Exception e) {
            if (bridge != null) {
                bridge.close();
            }
            for (int i = started.size() - 1; i >= 0; i--) {
                try {
                    started.get(i).close();
                } catch (IOException closeError) {
                    e.addSuppressed(closeError);
                }
            }
            socketWorkers.shutdownNow();
            fulfillment.shutdown();
            throw e;
        }
        tcpServer = tcp;
        tlsServer = tls;
        udpService = udp;
        nioEventHub = eventHub;
        nioSseBridge = bridge;
    }

    public Message handle(Message request, String user, String role, boolean secure) {
        Session session = new Session(secure);
        session.user = user;
        session.role = role;
        return processor.handle(request, session);
    }

    public Message handleTcp(Message request, String username, String role) {
        return tcpGateway.exchange(request, username, role);
    }

    public Message handleTls(Message request, String username, String role) {
        return tlsGateway.exchange(request, username, role);
    }

    public int tcpPort() {
        return tcpServer.port();
    }

    public int udpPort() {
        return udpService.port();
    }

    public int tlsPort() {
        return tlsServer.port();
    }

    public int nioPort() throws IOException {
        return nioEventHub.port();
    }

    public String nioSubscriptionKey() {
        return gatewayKey;
    }

    public Map<String, Object> snapshot() {
        return MessageMaps.snapshot(
                state.allIncidents(),
                state.allTeams(),
                state.allSupplies(),
                state.inventory.snapshot());
    }

    public List<Map<String, Object>> snapshotEvents() {
        List<Map<String, Object>> events = new ArrayList<>();
        state.allIncidents().forEach(message -> events.add(snapshotEvent(Protocol.TOPIC_INCIDENTS, message)));
        state.allTeams().forEach(message -> events.add(snapshotEvent(Protocol.TOPIC_TEAMS, message)));
        state.allSupplies().forEach(message -> events.add(snapshotEvent(Protocol.TOPIC_SUPPLIES, message)));
        state.inventory.snapshot().forEach(message -> events.add(snapshotEvent(Protocol.TOPIC_STOCK, message)));
        return events;
    }

    private Map<String, Object> snapshotEvent(String topic, Message entity) {
        return MessageMaps.eventMap(WebEvents.event(topic, entity).put("snapshot", true));
    }

    private List<Message> snapshotNioMessages() {
        List<Message> events = new ArrayList<>();
        state.allIncidents().forEach(message -> events.add(EventHub.event(Protocol.TOPIC_INCIDENTS, message)));
        state.allTeams().forEach(message -> events.add(EventHub.event(Protocol.TOPIC_TEAMS, message)));
        state.allSupplies().forEach(message -> events.add(EventHub.event(Protocol.TOPIC_SUPPLIES, message)));
        state.inventory.snapshot().forEach(message -> events.add(EventHub.event(Protocol.TOPIC_STOCK, message)));
        return events;
    }

    private static EventHub eventHubRef(AtomicReference<EventHub> reference) {
        EventHub hub = reference.get();
        if (hub == null) {
            throw new IllegalStateException("NIO event hub is not initialized");
        }
        return hub;
    }

    @Override
    public void close() {
        nioSseBridge.close();
        closeNetworkService("TLS", tlsServer);
        closeNetworkService("TCP", tcpServer);
        closeNetworkService("UDP", udpService);
        closeNetworkService("NIO", nioEventHub);
        socketWorkers.shutdownNow();
        fulfillment.shutdown();
    }

    private static void closeNetworkService(String name, Closeable service) {
        try {
            service.close();
        } catch (IOException e) {
            System.err.println("[NETWORK] " + name + " shutdown failed: " + e.getMessage());
        }
    }
}
