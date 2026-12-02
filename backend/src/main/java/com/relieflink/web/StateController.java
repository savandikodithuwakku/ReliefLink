package com.relieflink.web;

import com.relieflink.shared.Protocol;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class StateController {

    private final ReliefWebEngine engine;
    private final SseEventBus eventBus;
    private final UserSessions sessions;

    public StateController(ReliefWebEngine engine, SseEventBus eventBus, UserSessions sessions) {
        this.engine = engine;
        this.eventBus = eventBus;
        this.sessions = sessions;
    }

    @GetMapping("/state")
    public Map<String, Object> state(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        UserSessions.Principal principal = sessions.require(authorization);
        return RoleDataAccess.snapshot(engine.snapshot(), principal);
    }

    @GetMapping("/events")
    public SseEmitter events(@RequestParam String token) {
        UserSessions.Principal principal = sessions.requireToken(token);
        SseEmitter emitter = eventBus.subscribe(event -> event instanceof Map<?, ?> map
                && RoleDataAccess.mayReceive(stringMap(map), principal));
        eventBus.sendTo(emitter, Map.of("type", "SNAPSHOT_START"));
        engine.snapshotEvents().stream()
                .filter(event -> RoleDataAccess.mayReceive(event, principal))
                .forEach(event -> eventBus.sendTo(emitter, event));
        eventBus.sendTo(emitter, Map.of("type", Protocol.SNAPSHOT_END));
        return emitter;
    }

    private static Map<String, Object> stringMap(Map<?, ?> event) {
        java.util.Map<String, Object> result = new java.util.LinkedHashMap<>();
        event.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }
}
