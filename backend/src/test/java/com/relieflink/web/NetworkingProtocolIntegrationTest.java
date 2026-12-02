package com.relieflink.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.relieflink.member1_resident.Message;
import com.relieflink.member3_coordinator.TlsConfig;
import com.relieflink.member5_livehub.EventHub;
import com.relieflink.shared.Protocol;
import com.relieflink.shared.ReliefException;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import org.junit.jupiter.api.Test;

class NetworkingProtocolIntegrationTest {

    @Test
    void nioHubCompletesPartiallyWrittenLargeFrames() throws Exception {
        String key = "nio-test-key";
        try (EventHub hub = new EventHub("127.0.0.1", 0, List::of, key, message -> { })) {
            hub.start();
            try (NioClient slowReader = new NioClient("localhost", hub.port())) {
                slowReader.setReceiveBufferSize(512);
                slowReader.subscribeInFragments(key);
                slowReader.await(message -> "SNAPSHOT_END".equals(message.type()), Duration.ofSeconds(5));

                String body = "R".repeat(32 * 1024);
                for (int index = 0; index < 128; index++) {
                    hub.publish(Message.of(Protocol.EVENT).put("topic", Protocol.TOPIC_ALERTS)
                            .put("id", "FRAME-" + index).put("text", body));
                }
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (hub.partialWriteCount() == 0 && System.nanoTime() < deadline) {
                    Thread.sleep(10);
                }
                assertTrue(hub.partialWriteCount() > 0, "server should resume at least one partially written frame");
                Message firstFrame = slowReader.await(message -> "FRAME-0".equals(message.get("id")),
                        Duration.ofSeconds(15));
                assertEquals(body.length(), firstFrame.get("text").length());
            }
        }
    }

    @Test
    void realSocketWorkflowsShareStateAndFanOutThroughUdpNioAndTls() throws Exception {
        NetworkingProperties settings = ephemeralSettings();
        try (ReliefWebEngine engine = new ReliefWebEngine(new SseEventBus(), settings)) {
            assertEquals(InetAddress.getLoopbackAddress().getHostAddress(),
                    InetAddress.getByName("localhost").getHostAddress());
            assertThrows(UnknownHostException.class, () -> InetAddress.getByName("relieflink.invalid.invalid"));

            var firstCreate = CompletableFuture.supplyAsync(() -> engine.handleTcp(incident("Galle", "MEDIUM"),
                    "resident", "RESIDENT"));
            var secondCreate = CompletableFuture.supplyAsync(() -> engine.handleTcp(incident("Matara", "MEDIUM"),
                    "resident", "RESIDENT"));
            Message first = firstCreate.get(5, TimeUnit.SECONDS);
            Message second = secondCreate.get(5, TimeUnit.SECONDS);
            assertEquals(Protocol.ACK, first.type());
            assertEquals(Protocol.ACK, second.type());
            assertNotNull(first.get("reqId"));
            assertNotEquals(first.get("reqId"), second.get("reqId"));
            assertNotEquals(first.get("id"), second.get("id"));

            try (Socket malformed = new Socket("localhost", engine.tcpPort())) {
                malformed.getOutputStream().write("not-a-message\n".getBytes(StandardCharsets.UTF_8));
                malformed.getOutputStream().flush();
                String response = new String(malformed.getInputStream().readNBytes(512), StandardCharsets.UTF_8);
                assertTrue(response.contains("type=ERROR"));
            }
            try (Socket unauthenticated = new Socket("localhost", engine.tcpPort())) {
                unauthenticated.getOutputStream().write((Message.of(Protocol.INCIDENT_CREATE).encode() + "\n")
                        .getBytes(StandardCharsets.UTF_8));
                unauthenticated.getOutputStream().flush();
                String response = new String(unauthenticated.getInputStream().readNBytes(512), StandardCharsets.UTF_8);
                assertTrue(response.contains("Gateway+authentication+failed"));
            }

            Message login = engine.handleTls(Message.of(Protocol.LOGIN)
                    .put("username", "coordinator").put("password", "relief123"),
                    "coordinator", "COORDINATOR");
            assertEquals(Protocol.ACK, login.type());
            assertEquals("COORDINATOR", login.get("role"));

            SSLParameters tlsParameters = new SSLParameters();
            tlsParameters.setEndpointIdentificationAlgorithm("HTTPS");
            try (SSLSocket secureSocket = (SSLSocket) TlsConfig
                    .clientContext(settings.getTlsTrustStore(), settings.getTlsStorePassword())
                    .getSocketFactory().createSocket("localhost", engine.tlsPort())) {
                secureSocket.setSSLParameters(tlsParameters);
                secureSocket.startHandshake();
                assertTrue(List.of("TLSv1.2", "TLSv1.3").contains(secureSocket.getSession().getProtocol()));
                Certificate[] peerCertificates = secureSocket.getSession().getPeerCertificates();
                assertTrue(peerCertificates.length > 0);
                try (BufferedWriter output = new BufferedWriter(
                             new java.io.OutputStreamWriter(secureSocket.getOutputStream(), StandardCharsets.UTF_8));
                     BufferedReader input = new BufferedReader(
                             new java.io.InputStreamReader(secureSocket.getInputStream(), StandardCharsets.UTF_8))) {
                    output.write(Message.of(Protocol.LOGIN).put("username", "coordinator")
                            .put("password", "relief123").encode());
                    output.write('\n');
                    output.flush();
                    assertTrue(input.readLine().contains("Gateway+authentication+failed"));
                }
            }
            Message denied = engine.handleTls(Message.of(Protocol.INCIDENT_PRIORITY)
                    .put("incidentId", "INC-001").put("priority", "HIGH"), "resident", "RESIDENT");
            assertEquals(Protocol.ERROR, denied.type());
            assertTrue(denied.get("message").contains("COORDINATOR"));

            try (NioClient unauthorized = new NioClient("localhost", engine.nioPort())) {
                unauthorized.subscribeInFragments("");
                assertEquals(Protocol.ERROR,
                        unauthorized.await(message -> Protocol.ERROR.equals(message.type()), Duration.ofSeconds(5))
                                .type());
            }

            try (NioClient firstDashboard = new NioClient("localhost", engine.nioPort());
                 NioClient secondDashboard = new NioClient("localhost", engine.nioPort())) {
                firstDashboard.subscribeInFragments(engine.nioSubscriptionKey());
                secondDashboard.subscribeInFragments(engine.nioSubscriptionKey());
                firstDashboard.await(message -> "SNAPSHOT_END".equals(message.type()), Duration.ofSeconds(5));
                secondDashboard.await(message -> "SNAPSHOT_END".equals(message.type()), Duration.ofSeconds(5));

                Message urgent = engine.handleTcp(incident("Galle Fort", "CRITICAL"), "resident", "RESIDENT");
                assertEquals(Protocol.ACK, urgent.type());
                Message incidentUpdate = firstDashboard.await(event -> urgent.get("id").equals(event.get("id")),
                        Duration.ofSeconds(5));
                assertEquals(Protocol.TOPIC_INCIDENTS, incidentUpdate.get("topic"));
                Message udpAlert = firstDashboard.await(event -> "URGENT_INCIDENT".equals(event.get("alertType")),
                        Duration.ofSeconds(5));
                assertEquals(Protocol.TOPIC_ALERTS, udpAlert.get("topic"));
                secondDashboard.await(event -> urgent.get("id").equals(event.get("id")),
                        Duration.ofSeconds(5));
                assertEquals(Protocol.ACK, engine.handleTcp(Message.of(Protocol.TEAM_REGISTER)
                        .put("teamId", "TEAM-A").put("name", "Alpha Boat Rescue"),
                        "rescue", "RESCUE_TEAM").type());
                assertEquals(Protocol.ACK, engine.handleTls(Message.of(Protocol.ASSIGN_TEAM)
                        .put("incidentId", urgent.get("id")).put("teamId", "TEAM-A"),
                        "coordinator", "COORDINATOR").type());
                Message assignmentAlert = firstDashboard.await(
                        event -> "ASSIGNMENT_OFFER".equals(event.get("alertType")), Duration.ofSeconds(5));
                assertEquals(Protocol.TOPIC_ALERTS, assignmentAlert.get("topic"));
                Message offer = engine.handleTcp(Message.of(Protocol.MY_ASSIGNMENT).put("teamId", "TEAM-A"),
                        "rescue", "RESCUE_TEAM");
                assertEquals(urgent.get("id"), Message.decode(offer.get("offer")).get("id"));
                assertEquals(Protocol.ACK, engine.handleTcp(Message.of(Protocol.ASSIGNMENT_ACCEPT)
                        .put("teamId", "TEAM-A").put("incidentId", urgent.get("id")),
                        "rescue", "RESCUE_TEAM").type());
                for (String status : List.of("EN_ROUTE", "IN_PROGRESS", "RESOLVED")) {
                    assertEquals(Protocol.ACK, engine.handleTcp(Message.of(Protocol.INCIDENT_STATUS)
                            .put("teamId", "TEAM-A").put("incidentId", urgent.get("id")).put("status", status),
                            "rescue", "RESCUE_TEAM").type());
                    if ("EN_ROUTE".equals(status)) {
                        Message backwards = engine.handleTcp(Message.of(Protocol.INCIDENT_STATUS)
                                .put("teamId", "TEAM-A").put("incidentId", urgent.get("id"))
                                .put("status", "EN_ROUTE"), "rescue", "RESCUE_TEAM");
                        assertEquals(Protocol.ERROR, backwards.type());
                        assertTrue(backwards.get("message").contains("back to EN_ROUTE"));
                    }
                }
                assertEquals(Protocol.ACK, engine.handleTls(Message.of(Protocol.INCIDENT_CLOSE)
                        .put("incidentId", urgent.get("id")), "coordinator", "COORDINATOR").type());

                sendDatagram(engine.udpPort(), Message.of(Protocol.ALERT).put("alertId", "DUP-UDP-1")
                        .put("alertType", "TEST_DUPLICATE").put("text", "deduplication check")
                        .put("gatewayKey", engine.nioSubscriptionKey()));
                firstDashboard.await(event -> "DUP-UDP-1".equals(event.get("alertId")), Duration.ofSeconds(5));
                sendDatagram(engine.udpPort(), Message.of(Protocol.ALERT).put("alertId", "DUP-UDP-1")
                        .put("alertType", "TEST_DUPLICATE").put("text", "duplicate")
                        .put("gatewayKey", engine.nioSubscriptionKey()));
                assertFalse(firstDashboard.hasMessage(
                        event -> "DUP-UDP-1".equals(event.get("alertId")), Duration.ofMillis(300)));

                firstDashboard.close();
                Message later = engine.handleTcp(incident("Weligama", "MEDIUM"), "resident", "RESIDENT");
                assertEquals(Protocol.ACK, later.type());
                assertNotNull(secondDashboard.await(event -> later.get("id").equals(event.get("id")),
                        Duration.ofSeconds(5)));
            }

            try (NioClient reconnected = new NioClient("localhost", engine.nioPort())) {
                reconnected.subscribeInFragments(engine.nioSubscriptionKey());
                List<Message> snapshot = reconnected.readThroughSnapshotEnd(Duration.ofSeconds(5));
                assertTrue(snapshot.stream().anyMatch(event -> "INC-003".equals(event.get("id"))
                        && Boolean.parseBoolean(event.get("snapshot"))));
            }

            Message supplyOne = engine.handleTcp(supply(10), "resident", "RESIDENT");
            Message supplyTwo = engine.handleTcp(supply(10), "resident", "RESIDENT");
            assertEquals(Protocol.ACK, supplyOne.type());
            assertEquals(Protocol.ACK, supplyTwo.type());
            assertEquals(Protocol.ACK, engine.handleTls(Message.of(Protocol.SUPPLY_APPROVE)
                    .put("requestId", supplyOne.get("id")), "coordinator", "COORDINATOR").type());
            assertEquals(Protocol.ACK, engine.handleTls(Message.of(Protocol.SUPPLY_APPROVE)
                    .put("requestId", supplyTwo.get("id")), "coordinator", "COORDINATOR").type());

            var reserveOne = CompletableFuture.supplyAsync(() -> engine.handleTcp(
                    Message.of(Protocol.STOCK_RESERVE).put("requestId", supplyOne.get("id")),
                    "center", "RELIEF_CENTER"));
            var reserveTwo = CompletableFuture.supplyAsync(() -> engine.handleTcp(
                    Message.of(Protocol.STOCK_RESERVE).put("requestId", supplyTwo.get("id")),
                    "center", "RELIEF_CENTER"));
            List<Message> reservations = List.of(
                    reserveOne.get(10, TimeUnit.SECONDS), reserveTwo.get(10, TimeUnit.SECONDS));
            assertEquals(1, reservations.stream().filter(reply -> Protocol.ACK.equals(reply.type())).count());
            assertEquals(1, reservations.stream().filter(reply -> Protocol.ERROR.equals(reply.type())).count());
            int failedIndex = Protocol.ERROR.equals(reservations.get(0).type()) ? 0 : 1;
            List<?> inventory = (List<?>) engine.snapshot().get("inventory");
            Map<?, ?> water = null;
            for (Object stock : inventory) {
                if (stock instanceof Map<?, ?> entry && "WATER".equals(entry.get("item"))) {
                    water = entry;
                    break;
                }
            }
            assertNotNull(water);
            Number remaining = (Number) water.get("available");
            assertEquals(5L, remaining.longValue());
            assertTrue(remaining.longValue() >= 0);

            try (NioClient monitoring = new NioClient("localhost", engine.nioPort())) {
                monitoring.subscribeInFragments(engine.nioSubscriptionKey());
                monitoring.await(message -> "SNAPSHOT_END".equals(message.type()), Duration.ofSeconds(5));
                Message shortage = engine.handleTcp(Message.of(Protocol.STOCK_RESERVE)
                        .put("requestId", failedIndex == 0 ? supplyOne.get("id") : supplyTwo.get("id")),
                        "center", "RELIEF_CENTER");
                assertEquals(Protocol.ERROR, shortage.type());
                Message alert = monitoring.await(message -> "STOCK_LOW".equals(message.get("alertType")),
                        Duration.ofSeconds(5));
                assertEquals(Protocol.TOPIC_ALERTS, alert.get("topic"));
            }
        }
    }

    @Test
    void lostUdpAssignmentAlertDoesNotLoseTcpAssignmentState() throws Exception {
        NetworkingProperties settings = ephemeralSettings();
        settings.setUdpDropRate(1);
        try (ReliefWebEngine engine = new ReliefWebEngine(new SseEventBus(), settings)) {
            Message incident = engine.handleTcp(incident("Galle", "CRITICAL"), "resident", "RESIDENT");
            assertEquals(Protocol.ACK, incident.type());
            assertEquals(Protocol.ACK, engine.handleTcp(Message.of(Protocol.TEAM_REGISTER)
                    .put("teamId", "TEAM-A").put("name", "Alpha Boat Rescue"), "rescue", "RESCUE_TEAM").type());
            assertEquals(Protocol.ACK, engine.handleTls(Message.of(Protocol.ASSIGN_TEAM)
                    .put("incidentId", incident.get("id")).put("teamId", "TEAM-A"),
                    "coordinator", "COORDINATOR").type());

            Message reliableRecovery = engine.handleTcp(Message.of(Protocol.MY_ASSIGNMENT)
                    .put("teamId", "TEAM-A"), "rescue", "RESCUE_TEAM");
            assertEquals(Protocol.ACK, reliableRecovery.type());
            assertEquals(incident.get("id"), Message.decode(reliableRecovery.get("offer")).get("id"));
        }
    }

    private static NetworkingProperties ephemeralSettings() {
        NetworkingProperties settings = new NetworkingProperties();
        settings.setTcpHost("127.0.0.1");
        settings.setTcpGatewayHost("localhost");
        settings.setTcpPort(0);
        settings.setUdpHost("127.0.0.1");
        settings.setUdpTargetHost("localhost");
        settings.setUdpPort(0);
        settings.setTlsHost("127.0.0.1");
        settings.setTlsGatewayHost("localhost");
        settings.setTlsPort(0);
        settings.setNioHost("127.0.0.1");
        settings.setNioGatewayHost("localhost");
        settings.setNioPort(0);
        return settings;
    }

    private static Message incident(String location, String severity) {
        return Message.of(Protocol.INCIDENT_CREATE).put("residentId", "RES-001")
                .put("incidentType", "FLOOD").put("location", location)
                .put("severity", severity).put("people", 2).put("description", "Needs assistance");
    }

    private static Message supply(int quantity) {
        return Message.of(Protocol.SUPPLY_REQUEST).put("residentId", "RES-001")
                .put("item", "WATER").put("quantity", quantity).put("location", "Galle");
    }

    private static void sendDatagram(int port, Message message) throws IOException {
        byte[] bytes = message.encode().getBytes(StandardCharsets.UTF_8);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.send(new DatagramPacket(bytes, bytes.length,
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), port)));
        }
    }

    private static final class NioClient implements Closeable {

        private final SocketChannel channel;
        private final Selector selector;
        private final SelectionKey key;
        private final StringBuilder partialFrame = new StringBuilder();
        private final Queue<Message> messages = new ArrayDeque<>();
        private final ByteBuffer readBuffer = ByteBuffer.allocate(31);

        NioClient(String host, int port) throws IOException {
            selector = Selector.open();
            channel = SocketChannel.open();
            channel.configureBlocking(false);
            channel.connect(new InetSocketAddress(InetAddress.getByName(host), port));
            key = channel.register(selector, SelectionKey.OP_CONNECT);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (!channel.finishConnect()) {
                if (System.nanoTime() >= deadline) {
                    throw new IOException("Timed out connecting NIO test client");
                }
                selector.select(50);
                selector.selectedKeys().clear();
            }
            key.interestOps(SelectionKey.OP_READ);
        }

        void subscribeInFragments(String subscriptionKey) throws Exception {
            String frame = Message.of("SUBSCRIBE").put("topics", "all")
                    .put("key", subscriptionKey).encode() + "\n";
            byte[] bytes = frame.getBytes(StandardCharsets.UTF_8);
            write(ByteBuffer.wrap(bytes, 0, Math.min(7, bytes.length)));
            Thread.sleep(25);
            write(ByteBuffer.wrap(bytes, Math.min(7, bytes.length), bytes.length - Math.min(7, bytes.length)));
        }

        void setReceiveBufferSize(int bytes) throws IOException {
            channel.setOption(java.net.StandardSocketOptions.SO_RCVBUF, bytes);
        }

        private void write(ByteBuffer data) throws IOException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (data.hasRemaining()) {
                if (channel.write(data) == 0) {
                    if (System.nanoTime() >= deadline) {
                        throw new IOException("Timed out writing NIO test frame");
                    }
                    key.interestOps(SelectionKey.OP_READ | SelectionKey.OP_WRITE);
                    selector.select(50);
                    selector.selectedKeys().clear();
                }
            }
            key.interestOps(SelectionKey.OP_READ);
        }

        Message await(Predicate<Message> match, Duration timeout) throws Exception {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (System.nanoTime() < deadline) {
                Message queued = messages.poll();
                if (queued != null) {
                    if (match.test(queued)) {
                        return queued;
                    }
                    continue;
                }
                selector.select(Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())));
                if (selector.selectedKeys().remove(key) && key.isReadable()) {
                    int count = channel.read(readBuffer);
                    if (count < 0) {
                        throw new IOException("NIO server closed the test connection");
                    }
                    drainFrames();
                }
            }
            throw new AssertionError("Timed out waiting for expected NIO event");
        }

        boolean hasMessage(Predicate<Message> match, Duration timeout) throws Exception {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (System.nanoTime() < deadline) {
                Message queued = messages.poll();
                if (queued != null) {
                    if (match.test(queued)) {
                        return true;
                    }
                    continue;
                }
                selector.select(Math.max(1, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())));
                if (selector.selectedKeys().remove(key) && key.isReadable()) {
                    int count = channel.read(readBuffer);
                    if (count < 0) {
                        return false;
                    }
                    drainFrames();
                }
            }
            return messages.stream().anyMatch(match);
        }

        List<Message> readThroughSnapshotEnd(Duration timeout) throws Exception {
            List<Message> snapshot = new ArrayList<>();
            long deadline = System.nanoTime() + timeout.toNanos();
            while (System.nanoTime() < deadline) {
                Message message = await(any -> true,
                        Duration.ofNanos(Math.max(1, deadline - System.nanoTime())));
                if ("SNAPSHOT_END".equals(message.type())) {
                    return snapshot;
                }
                snapshot.add(message);
            }
            throw new AssertionError("Timed out waiting for NIO snapshot completion");
        }

        private void drainFrames() throws ReliefException {
            readBuffer.flip();
            while (readBuffer.hasRemaining()) {
                char character = (char) (readBuffer.get() & 0xff);
                if (character == '\n') {
                    if (!partialFrame.isEmpty()) {
                        messages.add(Message.decode(partialFrame.toString()));
                        partialFrame.setLength(0);
                    }
                } else if (character != '\r') {
                    partialFrame.append(character);
                }
            }
            readBuffer.clear();
        }

        @Override
        public void close() throws IOException {
            channel.close();
            selector.close();
        }
    }
}
