package com.relieflink.member2_rescue;

import com.relieflink.member1_resident.Message;
import com.relieflink.shared.Protocol;
import com.relieflink.shared.ReliefException;
import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Real UDP alert sender/receiver; incoming alerts are handed to the live event pipeline. */
public final class UdpAlertService implements Closeable {

    private static final int MAX_DATAGRAM_BYTES = 4096;

    private final DatagramSocket socket;
    private final SocketAddress destination;
    private final Consumer<Message> onAlert;
    private final Consumer<String> log;
    private final String gatewayKey;
    private final double dropRate;
    private final AtomicLong alertSequence = new AtomicLong();
    private final Map<String, Long> receivedIds = new ConcurrentHashMap<>();
    private volatile boolean running = true;
    private Thread receiver;

    public UdpAlertService(String bindHost, String targetHost, int port,
                           double dropRate, String gatewayKey,
                           Consumer<Message> onAlert, Consumer<String> log) throws IOException {
        if (dropRate < 0 || dropRate > 1) {
            throw new IllegalArgumentException("UDP drop rate must be between 0 and 1");
        }
        InetAddress bindAddress = InetAddress.getByName(bindHost);
        InetAddress targetAddress = InetAddress.getByName(targetHost);
        socket = new DatagramSocket(new InetSocketAddress(bindAddress, port));
        destination = new InetSocketAddress(targetAddress, socket.getLocalPort());
        this.dropRate = dropRate;
        this.gatewayKey = gatewayKey;
        this.onAlert = onAlert;
        this.log = log;
    }

    public synchronized void start() {
        if (receiver != null) {
            return;
        }
        receiver = new Thread(this::receiveLoop, "relieflink-udp-alert-receiver");
        receiver.setDaemon(true);
        receiver.start();
        log.accept("[UDP] Alert datagrams listening at " + socket.getLocalSocketAddress());
    }

    public int port() {
        return socket.getLocalPort();
    }

    public SocketAddress address() {
        return socket.getLocalSocketAddress();
    }

    public String sendAlert(String group, String targetId, String alertType, String text, Message details) {
        String id = "AL-" + alertSequence.incrementAndGet();
        Message alert = Message.of(Protocol.ALERT)
                .put("alertId", id)
                .put("group", group)
                .put("target", targetId == null ? group : targetId)
                .put("alertType", alertType)
                .put("text", text)
                .put("gatewayKey", gatewayKey)
                .put("sentAt", System.currentTimeMillis());
        if (details != null) {
            details.fields().forEach((key, value) -> {
                if (!"type".equals(key)) {
                    alert.put(key, value);
                }
            });
        }
        byte[] bytes = alert.encode().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_DATAGRAM_BYTES) {
            throw new IllegalArgumentException("UDP alert exceeds " + MAX_DATAGRAM_BYTES + " bytes");
        }
        if (ThreadLocalRandom.current().nextDouble() < dropRate) {
            log.accept("[UDP] Simulated lost datagram " + id + " to " + destination);
            return id;
        }
        try {
            socket.send(new DatagramPacket(bytes, bytes.length, destination));
            log.accept("[UDP] Sent " + alertType + " " + id + " to " + destination);
        } catch (IOException e) {
            log.accept("[UDP] Failed to send " + id + ": " + e.getMessage());
        }
        return id;
    }

    private void receiveLoop() {
        byte[] buffer = new byte[MAX_DATAGRAM_BYTES];
        while (running) {
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            try {
                socket.receive(packet);
                Message alert = Message.decode(new String(
                        packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8));
                if (!Protocol.ALERT.equals(alert.type())) {
                    log.accept("[UDP] Ignored unexpected datagram type: " + alert.type());
                    continue;
                }
                if (!MessageDigest.isEqual(gatewayKey.getBytes(StandardCharsets.UTF_8),
                        alert.get("gatewayKey", "").getBytes(StandardCharsets.UTF_8))) {
                    log.accept("[UDP] Ignored unauthenticated alert datagram");
                    continue;
                }
                String id = alert.get("alertId", "");
                if (id.isBlank()) {
                    log.accept("[UDP] Ignored alert without alertId");
                    continue;
                }
                long now = System.currentTimeMillis();
                receivedIds.entrySet().removeIf(entry -> entry.getValue() < now - 60_000);
                if (receivedIds.putIfAbsent(id, now) == null) {
                    Message publicAlert = Message.of(Protocol.ALERT);
                    alert.fields().forEach((key, value) -> {
                        if (!"gatewayKey".equals(key)) {
                            publicAlert.put(key, value);
                        }
                    });
                    onAlert.accept(publicAlert);
                    log.accept("[UDP] Received " + alert.get("alertType") + " " + id
                            + " from " + packet.getSocketAddress());
                } else {
                    log.accept("[UDP] Ignored duplicate alert " + id);
                }
            } catch (IOException e) {
                if (running) {
                    log.accept("[UDP] Receive failed: " + e.getMessage());
                }
            } catch (ReliefException e) {
                if (running) {
                    log.accept("[UDP] Ignored malformed alert: " + e.getMessage());
                }
            } catch (RuntimeException e) {
                if (running) {
                    log.accept("[UDP] Ignored malformed alert: " + e.getMessage());
                }
            }
        }
    }

    @Override
    public void close() {
        running = false;
        socket.close();
        if (receiver != null) {
            receiver.interrupt();
        }
    }
}
