package com.relieflink.member3_coordinator;

import com.relieflink.member1_resident.Message;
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
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;

/** TLS-only gateway for coordinator authentication and privileged business actions. */
public final class SecureCoordinatorServer implements Closeable {

    private static final Set<String> ALLOWED_TYPES = Set.of(
            Protocol.LOGIN, Protocol.SNAPSHOT, Protocol.INCIDENT_PRIORITY, Protocol.ASSIGN_TEAM,
            Protocol.INCIDENT_CLOSE, Protocol.SUPPLY_APPROVE, Protocol.SUPPLY_REJECT);

    private final SSLServerSocket serverSocket;
    private final ExecutorService clients;
    private final RequestProcessor processor;
    private final String gatewayKey;
    private final Consumer<String> log;
    private volatile boolean running = true;
    private Thread acceptor;

    public SecureCoordinatorServer(String host, int port, String keyStore, String password,
                                   ExecutorService clients, RequestProcessor processor,
                                   String gatewayKey, Consumer<String> log) throws Exception {
        this.clients = clients;
        this.processor = processor;
        this.gatewayKey = gatewayKey;
        this.log = log;
        SSLContext context = TlsConfig.serverContext(keyStore, password);
        serverSocket = (SSLServerSocket) context.getServerSocketFactory().createServerSocket();
        serverSocket.setEnabledProtocols(new String[] {"TLSv1.3", "TLSv1.2"});
        serverSocket.bind(new InetSocketAddress(InetAddress.getByName(host), port), 50);
    }

    public synchronized void start() {
        if (acceptor != null) {
            return;
        }
        acceptor = new Thread(this::acceptLoop, "relieflink-tls-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
        log.accept("[TLS] JSSE coordinator socket listening at " + serverSocket.getLocalSocketAddress());
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    private void acceptLoop() {
        while (running) {
            try {
                SSLSocket socket = (SSLSocket) serverSocket.accept();
                clients.execute(() -> serve(socket));
            } catch (IOException e) {
                if (running) {
                    log.accept("[TLS] Accept failed: " + e.getMessage());
                }
            }
        }
    }

    private void serve(SSLSocket socket) {
        try (SSLSocket client = socket) {
            client.setSoTimeout(5000);
            client.startHandshake();
            SSLSession tlsSession = client.getSession();
            try (BufferedReader input = new BufferedReader(
                         new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
                 BufferedWriter output = new BufferedWriter(
                         new OutputStreamWriter(client.getOutputStream(), StandardCharsets.UTF_8))) {
                String line = readBoundedLine(input);
                Message response;
                if (line == null || line.isBlank()) {
                    response = Message.of(Protocol.ERROR).put("message", "Invalid TLS request frame");
                } else {
                    try {
                        Message request = Message.decode(line);
                        if (!MessageDigest.isEqual(gatewayKey.getBytes(StandardCharsets.UTF_8),
                                request.get("_gatewayKey", "").getBytes(StandardCharsets.UTF_8))) {
                            response = Message.of(Protocol.ERROR).put("message", "Gateway authentication failed");
                        } else if (!ALLOWED_TYPES.contains(request.type())) {
                            response = Message.of(Protocol.ERROR).put("message", "Request is not allowed on TLS");
                        } else {
                            Session session = new Session(true);
                            session.user = request.get("_user");
                            session.role = request.get("_role");
                            response = processor.handle(request, session);
                            log.accept("[TLS] reqId=" + request.get("reqId", "-") + " " + request.type()
                                    + " from " + session.user + "/" + session.role + " -> " + response.type());
                        }

                    } catch (Exception e) {
                        response = Message.of(Protocol.ERROR).put("message", "Bad request: " + e.getMessage());
                    }
                }
                output.write(response.encode());
                output.write('\n');
                output.flush();
            }
            log.accept("[TLS] " + tlsSession.getProtocol() + " " + tlsSession.getCipherSuite()
                    + " coordinator request completed");
        } catch (IOException e) {
            if (running) {
                log.accept("[TLS] Socket failed: " + e.getMessage());
            }
        }
    }

    private static String readBoundedLine(BufferedReader input) throws IOException {
        StringBuilder line = new StringBuilder();
        int next;
        while ((next = input.read()) != -1 && next != '\n') {
            if (line.length() >= 64 * 1024) {
                throw new IOException("TLS request frame is too large");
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
