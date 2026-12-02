package com.relieflink.member5_livehub;

import com.relieflink.member1_resident.Message;
import com.relieflink.shared.Protocol;
import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Selector-driven, non-blocking fan-out hub for live domain and alert events. */
public final class EventHub implements Runnable, Closeable {

    private static final int MAX_FRAME = 64 * 1024;
    private static final int MAX_QUEUED = 5000;

    private static final class Client {
        final ByteBuffer readBuffer = ByteBuffer.allocate(MAX_FRAME);
        final Queue<ByteBuffer> writeQueue = new ArrayDeque<>();
        final Set<String> topics = new HashSet<>();
        boolean subscribed;
    }

    private final Selector selector;
    private final ServerSocketChannel server;
    private final ConcurrentLinkedQueue<Message> outbox = new ConcurrentLinkedQueue<>();
    private final Supplier<List<Message>> snapshotSupplier;
    private final String subscriptionKey;
    private final Consumer<String> log;
    private final AtomicInteger clientCount = new AtomicInteger();
    private final LongAdder partialWriteCount = new LongAdder();
    private volatile boolean running = true;
    private Thread selectorThread;

    public EventHub(String host, int port, Supplier<List<Message>> snapshotSupplier,
                    String subscriptionKey, Consumer<String> log) throws IOException {
        this.snapshotSupplier = snapshotSupplier;
        this.subscriptionKey = subscriptionKey;
        this.log = log;
        selector = Selector.open();
        server = ServerSocketChannel.open();
        server.bind(new InetSocketAddress(InetAddress.getByName(host), port));
        server.configureBlocking(false);
        server.register(selector, SelectionKey.OP_ACCEPT);
    }

    public static Message event(String topic, Message entity) {
        Message event = Message.of(Protocol.EVENT).put("topic", topic).put("kind", entity.type());
        entity.fields().forEach((key, value) -> {
            if (!"type".equals(key)) {
                event.put(key, value);
            }
        });
        return event;
    }

    public synchronized void start() {
        if (selectorThread != null) {
            return;
        }
        selectorThread = new Thread(this, "relieflink-nio-event-hub");
        selectorThread.setDaemon(true);
        selectorThread.start();
        log.accept("[NIO] Selector event hub listening at " + server.socket().getLocalSocketAddress());
    }

    public int port() throws IOException {
        return server.socket().getLocalPort();
    }

    public int connectedClients() {
        return clientCount.get();
    }

    public long partialWriteCount() {
        return partialWriteCount.sum();
    }

    public void publish(Message event) {
        outbox.add(event);
        selector.wakeup();
    }

    @Override
    public void run() {
        while (running) {
            try {
                selector.select(500);
                flushOutbox();
                Iterator<SelectionKey> selected = selector.selectedKeys().iterator();
                while (selected.hasNext()) {
                    SelectionKey key = selected.next();
                    selected.remove();
                    try {
                        if (!key.isValid()) {
                            continue;
                        }
                        if (key.isAcceptable()) {
                            acceptClients();
                        }
                        if (key.isValid() && key.isReadable()) {
                            read(key);
                        }
                        if (key.isValid() && key.isWritable()) {
                            write(key);
                        }
                    } catch (IOException e) {
                        disconnect(key, e.getMessage());
                    }
                }
            } catch (IOException e) {
                if (running) {
                    log.accept("[NIO] Selector failed: " + e.getMessage());
                }
            } catch (RuntimeException e) {
                if (running) {
                    log.accept("[NIO] Event loop recovered from a client error: " + e.getMessage());
                }
            }
        }
    }

    private void acceptClients() throws IOException {
        SocketChannel channel;
        while ((channel = server.accept()) != null) {
            channel.configureBlocking(false);
            Client client = new Client();
            channel.register(selector, SelectionKey.OP_READ, client);
            clientCount.incrementAndGet();
        }
    }

    private void read(SelectionKey key) throws IOException {
        SocketChannel channel = (SocketChannel) key.channel();
        Client client = (Client) key.attachment();
        int count = channel.read(client.readBuffer);
        if (count < 0) {
            disconnect(key, "client closed");
            return;
        }
        client.readBuffer.flip();
        int frameStart = client.readBuffer.position();
        for (int i = frameStart; i < client.readBuffer.limit(); i++) {
            if (client.readBuffer.get(i) == '\n') {
                byte[] frame = new byte[i - frameStart];
                client.readBuffer.get(frameStart, frame);
                handleFrame(key, client, new String(frame, StandardCharsets.UTF_8).trim());
                frameStart = i + 1;
            }
        }
        client.readBuffer.position(frameStart);
        client.readBuffer.compact();
        if (!client.readBuffer.hasRemaining()) {
            disconnect(key, "frame exceeded " + MAX_FRAME + " bytes");
        }
    }

    private void handleFrame(SelectionKey key, Client client, String frame) {
        if (frame.isEmpty()) {
            return;
        }
        try {
            Message request = Message.decode(frame);
            if ("SUBSCRIBE".equals(request.type())) {
                if (!MessageDigest.isEqual(subscriptionKey.getBytes(StandardCharsets.UTF_8),
                        request.get("key", "").getBytes(StandardCharsets.UTF_8))) {
                    enqueue(key, client, Message.of(Protocol.ERROR).put("message", "NIO subscription unauthorized"));
                    return;
                }
                client.topics.clear();
                client.topics.addAll(Arrays.asList(request.get("topics", "all").split(",")));
                client.subscribed = true;
                for (Message event : snapshotSupplier.get()) {
                    if (wants(client, event.get("topic", ""))) {
                        enqueue(key, client, event.put("snapshot", true));
                    }
                }
                enqueue(key, client, Message.of(Protocol.SNAPSHOT_END));
            } else if ("PING".equals(request.type())) {
                enqueue(key, client, Message.of("PONG"));
            } else {
                enqueue(key, client, Message.of(Protocol.ERROR).put("message", "Unknown NIO command"));
            }
        } catch (Exception e) {
            enqueue(key, client, Message.of(Protocol.ERROR).put("message", "Invalid NIO frame"));
        }
    }

    private void flushOutbox() {
        Message event;
        while ((event = outbox.poll()) != null) {
            for (SelectionKey key : selector.keys()) {
                if (key.isValid() && key.attachment() instanceof Client client
                        && wants(client, event.get("topic", ""))) {
                    enqueue(key, client, event);
                }
            }
        }
    }

    private static boolean wants(Client client, String topic) {
        return client.subscribed && (client.topics.contains("all") || client.topics.contains(topic));
    }

    private void enqueue(SelectionKey key, Client client, Message message) {
        if (!key.isValid()) {
            return;
        }
        if (client.writeQueue.size() >= MAX_QUEUED) {
            disconnect(key, "client exceeded NIO event queue limit");
            return;
        }
        client.writeQueue.add(ByteBuffer.wrap((message.encode() + "\n").getBytes(StandardCharsets.UTF_8)));
        key.interestOps(key.interestOps() | SelectionKey.OP_WRITE);
    }

    private void write(SelectionKey key) throws IOException {
        SocketChannel channel = (SocketChannel) key.channel();
        Client client = (Client) key.attachment();
        while (!client.writeQueue.isEmpty()) {
            ByteBuffer frame = client.writeQueue.peek();
            channel.write(frame);
            if (frame.hasRemaining()) {
                partialWriteCount.increment();
                return;
            }
            client.writeQueue.poll();
        }
        key.interestOps(key.interestOps() & ~SelectionKey.OP_WRITE);
    }

    private void disconnect(SelectionKey key, String reason) {
        if (key.attachment() instanceof Client) {
            clientCount.decrementAndGet();
            log.accept("[NIO] Dashboard disconnected: " + reason);
        }
        key.cancel();
        try {
            key.channel().close();
        } catch (IOException e) {
            log.accept("[NIO] Could not close a disconnected channel: " + e.getMessage());
        }
    }

    @Override
    public void close() throws IOException {
        running = false;
        selector.wakeup();
        for (SelectionKey key : selector.keys().toArray(SelectionKey[]::new)) {
            disconnect(key, "hub shutdown");
        }
        server.close();
        selector.close();
        if (selectorThread != null) {
            selectorThread.interrupt();
        }
    }
}
