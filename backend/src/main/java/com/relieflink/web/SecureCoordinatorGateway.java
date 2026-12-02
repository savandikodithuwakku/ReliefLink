package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.shared.Protocol;
import com.relieflink.shared.ReliefException;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;

/** Certificate-validating JSSE client used by Spring for all coordinator actions. */
public final class SecureCoordinatorGateway {

    private final String host;
    private final int port;
    private final String gatewayKey;
    private final SSLContext sslContext;
    private final AtomicLong requestSequence = new AtomicLong();

    public SecureCoordinatorGateway(String host, int port, String trustStore, String password, String gatewayKey)
            throws Exception {
        this.host = host;
        this.port = port;
        this.gatewayKey = gatewayKey;
        sslContext = com.relieflink.member3_coordinator.TlsConfig.clientContext(trustStore, password);
    }

    public Message exchange(Message request, String username, String role) {
        request.put("reqId", "HTTP-TLS-" + requestSequence.incrementAndGet())
                .put("_user", username)
                .put("_role", role)
                .put("_gatewayKey", gatewayKey);
        try {
            InetAddress.getByName(host);
            try (SSLSocket socket = (SSLSocket) sslContext.getSocketFactory().createSocket()) {
                socket.connect(new InetSocketAddress(host, port), 3000);
                socket.setSoTimeout(5000);
                SSLParameters parameters = socket.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                socket.setSSLParameters(parameters);
                socket.startHandshake();
                try (BufferedWriter output = new BufferedWriter(
                             new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                     BufferedReader input = new BufferedReader(
                             new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
                    output.write(request.encode());
                    output.write('\n');
                    output.flush();
                    String line = input.readLine();
                    if (line == null) {
                        throw new IOException("TLS service disconnected before response");
                    }
                    Message response = Message.decode(line);
                    if (!request.get("reqId").equals(response.get("reqId"))) {
                        throw new IOException("TLS response request ID did not match");
                    }
                    return response;
                }
            }
        } catch (IOException | ReliefException e) {
            throw new NetworkGatewayException("TLS request to " + host + ":" + port + " failed: " + e.getMessage(), e);
        }
    }

    public static boolean isAcknowledgement(Message response) {
        return Protocol.ACK.equals(response.type());
    }
}
