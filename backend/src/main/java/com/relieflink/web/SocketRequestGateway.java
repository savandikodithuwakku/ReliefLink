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
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;

/** Spring-to-domain TCP client; every mutation receives a framed protocol acknowledgement. */
public final class SocketRequestGateway {

    private final String host;
    private final int port;
    private final String gatewayKey;
    private final AtomicLong requestSequence = new AtomicLong();

    public SocketRequestGateway(String host, int port, String gatewayKey) {
        this.host = host;
        this.port = port;
        this.gatewayKey = gatewayKey;
    }

    public Message exchange(Message request, String username, String role) {
        request.put("reqId", "HTTP-TCP-" + requestSequence.incrementAndGet())
                .put("_user", username)
                .put("_role", role)
                .put("_secure", true)
                .put("_gatewayKey", gatewayKey);
        try {
            InetAddress resolved = InetAddress.getByName(host);
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(resolved, port), 3000);
                socket.setSoTimeout(5000);
                try (BufferedWriter output = new BufferedWriter(
                             new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                     BufferedReader input = new BufferedReader(
                             new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
                    output.write(request.encode());
                    output.write('\n');
                    output.flush();
                    String line = input.readLine();
                    if (line == null) {
                        throw new IOException("TCP service disconnected before acknowledgement");
                    }
                    Message response = Message.decode(line);
                    if (!request.get("reqId").equals(response.get("reqId"))) {
                        throw new IOException("TCP acknowledgement request ID did not match");
                    }
                    return response;
                }
            }
        } catch (IOException | ReliefException e) {
            throw new NetworkGatewayException("TCP request to " + host + ":" + port + " failed: " + e.getMessage(), e);
        }
    }

    public static boolean isAcknowledgement(Message response) {
        return Protocol.ACK.equals(response.type());
    }
}
