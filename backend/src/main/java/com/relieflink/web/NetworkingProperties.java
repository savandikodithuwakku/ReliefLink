package com.relieflink.web;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "relieflink.network")
public class NetworkingProperties {

    private String tcpHost = "127.0.0.1";
    private String tcpGatewayHost = "127.0.0.1";
    private int tcpPort = 5000;
    private String udpHost = "127.0.0.1";
    private String udpTargetHost = "127.0.0.1";
    private int udpPort = 5002;
    private double udpDropRate;
    private String tlsHost = "127.0.0.1";
    private String tlsGatewayHost = "localhost";
    private int tlsPort = 5443;
    private String nioHost = "127.0.0.1";
    private String nioGatewayHost = "127.0.0.1";
    private int nioPort = 5001;
    private String tlsKeyStore = "../certs/server-keystore.p12";
    private String tlsTrustStore = "../certs/client-truststore.p12";
    private String tlsStorePassword = "relieflink";

    public String getTcpHost() {
        return tcpHost;
    }

    public void setTcpHost(String tcpHost) {
        this.tcpHost = tcpHost;
    }

    public int getTcpPort() {
        return tcpPort;
    }

    public void setTcpPort(int tcpPort) {
        this.tcpPort = tcpPort;
    }

    public String getTcpGatewayHost() {
        return tcpGatewayHost;
    }

    public void setTcpGatewayHost(String tcpGatewayHost) {
        this.tcpGatewayHost = tcpGatewayHost;
    }

    public String getUdpHost() {
        return udpHost;
    }

    public void setUdpHost(String udpHost) {
        this.udpHost = udpHost;
    }

    public int getUdpPort() {
        return udpPort;
    }

    public void setUdpPort(int udpPort) {
        this.udpPort = udpPort;
    }

    public double getUdpDropRate() {
        return udpDropRate;
    }

    public void setUdpDropRate(double udpDropRate) {
        this.udpDropRate = udpDropRate;
    }

    public String getUdpTargetHost() {
        return udpTargetHost;
    }

    public void setUdpTargetHost(String udpTargetHost) {
        this.udpTargetHost = udpTargetHost;
    }

    public String getTlsHost() {
        return tlsHost;
    }

    public void setTlsHost(String tlsHost) {
        this.tlsHost = tlsHost;
    }

    public int getTlsPort() {
        return tlsPort;
    }

    public void setTlsPort(int tlsPort) {
        this.tlsPort = tlsPort;
    }

    public String getTlsGatewayHost() {
        return tlsGatewayHost;
    }

    public void setTlsGatewayHost(String tlsGatewayHost) {
        this.tlsGatewayHost = tlsGatewayHost;
    }

    public String getNioHost() {
        return nioHost;
    }

    public void setNioHost(String nioHost) {
        this.nioHost = nioHost;
    }

    public int getNioPort() {
        return nioPort;
    }

    public void setNioPort(int nioPort) {
        this.nioPort = nioPort;
    }

    public String getNioGatewayHost() {
        return nioGatewayHost;
    }

    public void setNioGatewayHost(String nioGatewayHost) {
        this.nioGatewayHost = nioGatewayHost;
    }

    public String getTlsKeyStore() {
        return tlsKeyStore;
    }

    public void setTlsKeyStore(String tlsKeyStore) {
        this.tlsKeyStore = tlsKeyStore;
    }

    public String getTlsTrustStore() {
        return tlsTrustStore;
    }

    public void setTlsTrustStore(String tlsTrustStore) {
        this.tlsTrustStore = tlsTrustStore;
    }

    public String getTlsStorePassword() {
        return tlsStorePassword;
    }

    public void setTlsStorePassword(String tlsStorePassword) {
        this.tlsStorePassword = tlsStorePassword;
    }
}
