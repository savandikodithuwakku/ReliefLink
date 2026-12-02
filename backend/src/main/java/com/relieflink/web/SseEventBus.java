package com.relieflink.web;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
public class SseEventBus {

    private static final Logger LOGGER = LoggerFactory.getLogger(SseEventBus.class);
    private final Map<SseEmitter, Predicate<Object>> clients = new ConcurrentHashMap<>();

    public SseEmitter subscribe() {
        return subscribe(event -> true);
    }

    public SseEmitter subscribe(Predicate<Object> eventFilter) {
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L);
        clients.put(emitter, eventFilter);
        emitter.onCompletion(() -> clients.remove(emitter));
        emitter.onTimeout(() -> {
            clients.remove(emitter);
            emitter.complete();
        });
        emitter.onError(error -> clients.remove(emitter));
        return emitter;
    }

    public void publish(Object event) {
        clients.forEach((emitter, eventFilter) -> {
            if (eventFilter.test(event)) {
                sendTo(emitter, event);
            }
        });
    }

    public void sendTo(SseEmitter emitter, Object event) {
        try {
            emitter.send(SseEmitter.event().name("relief-event").data(event));
        } catch (IOException | IllegalStateException e) {
            clients.remove(emitter);
            LOGGER.debug("Removed an SSE client after a failed event delivery", e);
        }
    }
}
