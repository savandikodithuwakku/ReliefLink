package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.member3_coordinator.AuthService;
import com.relieflink.shared.Protocol;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/coordinator")
public class CoordinatorController {

    private final UserSessions sessions;

    public CoordinatorController(UserSessions sessions) {
        this.sessions = sessions;
    }

    @GetMapping("/snapshot")
    public Map<String, Object> snapshot(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        Message response = sessions.handle(authorization, AuthService.ROLE_COORDINATOR, Message.of(Protocol.SNAPSHOT));
        if (Protocol.ERROR.equals(response.type())) {
            ApiResponses.from(response);
        }
        return Map.of(
                "incidents", MessageMaps.nestedList(response, "incidents"),
                "teams", MessageMaps.nestedList(response, "teams"),
                "supplies", MessageMaps.nestedList(response, "supplies"),
                "inventory", MessageMaps.nestedList(response, "stock"));
    }

    @PutMapping("/incidents/{incidentId}/priority")
    public Map<String, Object> priority(
                                        @RequestHeader(value = "Authorization", required = false) String authorization,
                                        @PathVariable String incidentId,
                                        @Valid @RequestBody ApiRequests.PriorityRequest request) {
        return ApiResponses.from(sessions.handle(authorization, AuthService.ROLE_COORDINATOR,
                Message.of(Protocol.INCIDENT_PRIORITY)
                .put("incidentId", incidentId).put("priority", request.priority())));
    }

    @PutMapping("/incidents/{incidentId}/assignment")
    public Map<String, Object> assign(
                                      @RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String incidentId,
                                      @Valid @RequestBody ApiRequests.TeamRequest request) {
        return ApiResponses.from(sessions.handle(authorization, AuthService.ROLE_COORDINATOR,
                Message.of(Protocol.ASSIGN_TEAM)
                .put("incidentId", incidentId).put("teamId", request.teamId())));
    }

    @PutMapping("/incidents/{incidentId}/close")
    public Map<String, Object> close(
                                     @RequestHeader(value = "Authorization", required = false) String authorization,
                                     @PathVariable String incidentId) {
        return ApiResponses.from(sessions.handle(authorization, AuthService.ROLE_COORDINATOR,
                Message.of(Protocol.INCIDENT_CLOSE)
                .put("incidentId", incidentId)));
    }

    @PutMapping("/supplies/{requestId}/decision")
    public Map<String, Object> decideSupply(
                                            @RequestHeader(value = "Authorization", required = false) String authorization,
                                            @PathVariable String requestId,
                                            @Valid @RequestBody ApiRequests.DecisionRequest request) {
        String type = request.approved() ? Protocol.SUPPLY_APPROVE : Protocol.SUPPLY_REJECT;
        return ApiResponses.from(sessions.handle(authorization, AuthService.ROLE_COORDINATOR,
                Message.of(type).put("requestId", requestId)));
    }
}
