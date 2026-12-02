package com.relieflink.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@EnableConfigurationProperties(NetworkingProperties.class)
public class ReliefLinkWebApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReliefLinkWebApplication.class, args);
    }

    @Bean
    ReliefWebEngine reliefWebEngine(SseEventBus eventBus, NetworkingProperties networkSettings) throws Exception {
        return new ReliefWebEngine(eventBus, networkSettings);
    }
}
