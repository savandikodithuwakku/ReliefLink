package com.relieflink.member3_coordinator;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** JSSE context creation with explicit PKCS12 trust and key stores. */
public final class TlsConfig {

    private TlsConfig() {
    }

    public static SSLContext serverContext(String keyStorePath, String password) throws Exception {
        KeyStore keyStore = load(keyStorePath, password);
        KeyManagerFactory managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        managers.init(keyStore, password.toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(managers.getKeyManagers(), null, null);
        return context;
    }

    public static SSLContext clientContext(String trustStorePath, String password) throws Exception {
        KeyStore trustStore = load(trustStorePath, password);
        TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        managers.init(trustStore);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, managers.getTrustManagers(), null);
        return context;
    }

    private static KeyStore load(String configuredPath, String password) throws Exception {
        Path path = resolve(configuredPath);
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(path)) {
            store.load(input, password.toCharArray());
        }
        return store;
    }

    private static Path resolve(String configuredPath) throws IOException {
        Path configured = Path.of(configuredPath);
        if (configured.isAbsolute() && Files.exists(configured)) {
            return configured;
        }
        Path workingDirectory = Path.of(System.getProperty("user.dir"));
        Path[] candidates = {
                configured.isAbsolute() ? configured : workingDirectory.resolve(configured),
                workingDirectory.resolve("certs").resolve(configured.getFileName()),
                workingDirectory.resolve("../certs").resolve(configured.getFileName())
        };
        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return candidate.toAbsolutePath().normalize();
            }
        }
        throw new IOException("TLS store not found: " + configuredPath);
    }
}
