package com.relieflink.member1_resident;

import com.relieflink.shared.Protocol;
import com.relieflink.shared.RequestProcessor;
import com.relieflink.shared.Session;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.InetSocketAddress;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/** One-request-per-connection TCP gateway into the application's shared request processor. */
public final class TcpRequestServer implements Closeable {

    private static final int MAX_FRAME_CHARS = 64 * 1024;
    private static final Set<String> ALLOWED_TYPES = Set.of(
            Protocol.INCIDENT_CREATE, Protocol.SUPPLY_REQUEST,
            Protocol.TEAM_REGISTER, Protocol.TEAM_AVAILABLE, Protocol.MY_ASSIGNMENT,
            Protocol.ASSIGNMENT_ACCEPT, Protocol.ASSIGNMENT_REJECT, Protocol.INCIDENT_STATUS,
            Protocol.STOCK_RESERVE, Protocol.STOCK_RESERVE_BATCH, Protocol.SUPPLY_STATUS, Protocol.STOCK_ADD);

    private final ServerSocket serverSocket;
    private final ExecutorService clients;
    private final RequestProcessor processor;
    private final Consumer<String> log;
    private final String gatewayKey;
    private volatile boolean running = true;
    private Thread acceptor;

    public TcpRequestServer(String host, int port, ExecutorService clients,
                            RequestProcessor processor, String gatewayKey,
                            Consumer<String> log) throws IOException {
        this.clients = clients;
        this.processor = processor;
        this.log = log;
        this.gatewayKey = gatewayKey;
        InetAddress address = InetAddress.getByName(host);
        serverSocket = new ServerSocket();
        serverSocket.bind(new InetSocketAddress(address, port), 50);
    }

    public synchronized void start() {
        if (acceptor != null) {
            return;
        }
        acceptor = new Thread(this::acceptLoop, "relieflink-tcp-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
        log.accept("[TCP] Listening at " + serverSocket.getLocalSocketAddress());
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    public SocketAddress address() {
        return serverSocket.getLocalSocketAddress();
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                clients.execute(() -> serve(socket));
            } catch (IOException e) {
                if (running) {
                    log.accept("[TCP] Accept failed: " + e.getMessage());
                }
            }
        }
    }

    private void serve(Socket socket) {
        try (Socket client = socket;
             BufferedReader input = new BufferedReader(
                     new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
             BufferedWriter output = new BufferedWriter(
                     new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8))) {
            client.setSoTimeout(5000);
            String line = readBoundedLine(input);
            Message response;
            if (line == null || line.isBlank()) {
                response = Message.of(Protocol.ERROR).put("message", "Empty request");
            } else {
                try {
                    Message request = Message.decode(line);
                    if (!MessageDigest.isEqual(gatewayKey.getBytes(StandardCharsets.UTF_8),
                            request.get("_gatewayKey", "").getBytes(StandardCharsets.UTF_8))) {
                        response = Message.of(Protocol.ERROR).put("message", "Gateway authentication failed");
                    } else if (!ALLOWED_TYPES.contains(request.type())) {
                        response = Message.of(Protocol.ERROR).put("message", "Request is not allowed on TCP");
                    } else {
                        Session session = new Session(Boolean.parseBoolean(request.get("_secure", "false")));
                        session.user = request.get("_user");
                        session.role = request.get("_role");
                        response = processor.handle(request, session);
                        log.accept("[TCP] reqId=" + request.get("reqId", "-") + " " + request.type()
                                + " from " + session.user + "/" + session.role + " -> " + response.type());
                    }
                } catch (Exception e) {
                    response = Message.of(Protocol.ERROR).put("message", "Bad request: " + e.getMessage());
                }
            }
            output.write(response.encode());
            output.write('\n');
            output.flush();
        } catch (IOException e) {
            if (running) {
                log.accept("[TCP] Client disconnected before acknowledgement: " + e.getMessage());
            }
        }
    }

    private static String readBoundedLine(BufferedReader input) throws IOException {
        StringBuilder line = new StringBuilder();
        int next;
        while ((next = input.read()) != -1 && next != '\n') {
            if (line.length() >= MAX_FRAME_CHARS) {
                throw new IOException("Request frame is too large");
            }
            if (next != '\r') {
                line.append((char) next);
            }
        }
        return next == -1 && line.isEmpty() ? null : line.toString();
    }

    @Override
    public void close() throws IOException {
        running = false;
        serverSocket.close();
        if (acceptor != null) {
            acceptor.interrupt();
        }
    }
}
