package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.member5_livehub.EventHub;
import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** Reconnecting NIO subscriber that forwards hub events into authenticated browser SSE. */
public final class NioSseBridge implements Closeable {

    private final String host;
    private final int port;
    private final String subscriptionKey;
    private final Consumer<Message> onEvent;
    private final Consumer<String> log;
    private volatile boolean running = true;
    private volatile SocketChannel channel;
    private Thread worker;

    public NioSseBridge(String host, int port, String subscriptionKey,
                        Consumer<Message> onEvent, Consumer<String> log) {
        this.host = host;
        this.port = port;
        this.subscriptionKey = subscriptionKey;
        this.onEvent = onEvent;
        this.log = log;
    }

    public synchronized void start() {
        if (worker != null) {
            return;
        }
        worker = new Thread(this::run, "relieflink-nio-sse-bridge");
        worker.setDaemon(true);
        worker.start();
    }

    private void run() {
        while (running) {
            try (SocketChannel client = SocketChannel.open()) {
                channel = client;
                InetAddress address = InetAddress.getByName(host);
                client.connect(new InetSocketAddress(address, port));
                client.configureBlocking(true);
                ByteBuffer subscribe = ByteBuffer.wrap((Message.of("SUBSCRIBE")
                        .put("topics", "all").put("client", "spring-sse-bridge").put("key", subscriptionKey)
                        .encode() + "\n").getBytes(StandardCharsets.UTF_8));
                while (subscribe.hasRemaining()) {
                    client.write(subscribe);
                }
                log.accept("[NIO] Spring SSE bridge connected to " + address.getHostAddress() + ":" + port);
                readFrames(client);
            } catch (IOException e) {
                if (running) {
                    log.accept("[NIO] SSE bridge disconnected; reconnecting: " + e.getMessage());
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            } finally {
                channel = null;
            }
        }
    }

    private void readFrames(SocketChannel client) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(256 * 1024);
        while (running) {
            int count = client.read(buffer);
            if (count < 0) {
                return;
            }
            buffer.flip();
            int frameStart = buffer.position();
            for (int index = frameStart; index < buffer.limit(); index++) {
                if (buffer.get(index) == '\n') {
                    byte[] frame = new byte[index - frameStart];
                    buffer.get(frameStart, frame);
                    frameStart = index + 1;
                    try {
                        Message message = Message.decode(new String(frame, StandardCharsets.UTF_8));
                        if ("EVENT".equals(message.type())) {
                            onEvent.accept(message);
                        }
                    } catch (Exception e) {
                        log.accept("[NIO] Ignored malformed hub event: " + e.getMessage());
                    }
                }
            }
            buffer.position(frameStart);
            buffer.compact();
            if (!buffer.hasRemaining()) {
                throw new IOException("NIO event frame exceeded 256 KB");
            }
        }
    }

    @Override
    public void close() {
        running = false;
        SocketChannel current = channel;
        if (current != null) {
            try {
                current.close();
            } catch (IOException e) {
                log.accept("[NIO] Could not close SSE bridge channel: " + e.getMessage());
            }
        }
        if (worker != null) {
            worker.interrupt();
        }
    }
}
