package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.member3_coordinator.AuthService;
import com.relieflink.shared.Protocol;
import jakarta.validation.Valid;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/teams")
public class RescueController {

    private final UserSessions sessions;

    public RescueController(UserSessions sessions) {
        this.sessions = sessions;
    }

    @PostMapping
    public Map<String, Object> register(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        UserSessions.Principal principal = sessions.require(authorization, AuthService.ROLE_RESCUE_TEAM);
        return ApiResponses.from(sessions.handleTcp(authorization, AuthService.ROLE_RESCUE_TEAM,
                Message.of(Protocol.TEAM_REGISTER)
                        .put("teamId", principal.subjectId()).put("name", principal.displayName())));
    }

    @PutMapping("/{teamId}/availability")
    public Map<String, Object> availability(
                                            @RequestHeader(value = "Authorization", required = false) String authorization,
                                            @PathVariable String teamId,
                                            @Valid @RequestBody ApiRequests.AvailabilityRequest request) {
        requireOwnTeam(authorization, teamId);
        return ApiResponses.from(sessions.handleTcp(authorization, AuthService.ROLE_RESCUE_TEAM,
                Message.of(Protocol.TEAM_AVAILABLE).put("teamId", teamId).put("availability", request.availability())));
    }

    @GetMapping("/{teamId}/assignment")
    public Map<String, Object> assignment(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable String teamId) throws Exception {
        requireOwnTeam(authorization, teamId);
        Message response = sessions.handleTcp(authorization, AuthService.ROLE_RESCUE_TEAM,
                Message.of(Protocol.MY_ASSIGNMENT).put("teamId", teamId));
        ApiResponses.from(response);
        Map<String, Object> result = new LinkedHashMap<>(MessageMaps.toMap(response));
        result.put("offer", MessageMaps.decodeNested(response, "offer"));
        result.put("current", MessageMaps.decodeNested(response, "current"));
        return result;
    }

    @PostMapping("/{teamId}/assignments/{incidentId}/accept")
    public Map<String, Object> accept(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable String teamId, @PathVariable String incidentId) {
        return assignmentAction(authorization, Protocol.ASSIGNMENT_ACCEPT, teamId, incidentId);
    }

    @PostMapping("/{teamId}/assignments/{incidentId}/reject")
    public Map<String, Object> reject(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable String teamId, @PathVariable String incidentId) {
        return assignmentAction(authorization, Protocol.ASSIGNMENT_REJECT, teamId, incidentId);
    }

    @PutMapping("/{teamId}/incidents/{incidentId}/status")
    public Map<String, Object> status(
                                      @RequestHeader(value = "Authorization", required = false) String authorization,
                                      @PathVariable String teamId, @PathVariable String incidentId,
                                      @Valid @RequestBody ApiRequests.IncidentStatusRequest request) {
        requireOwnTeam(authorization, teamId);
        return ApiResponses.from(sessions.handleTcp(authorization, AuthService.ROLE_RESCUE_TEAM,
                Message.of(Protocol.INCIDENT_STATUS).put("teamId", teamId).put("incidentId", incidentId)
                        .put("status", request.status())));
    }

    private Map<String, Object> assignmentAction(String authorization, String type, String teamId, String incidentId) {
        requireOwnTeam(authorization, teamId);
        return ApiResponses.from(sessions.handleTcp(authorization, AuthService.ROLE_RESCUE_TEAM,
                Message.of(type).put("teamId", teamId).put("incidentId", incidentId)));
    }

    private void requireOwnTeam(String authorization, String teamId) {
        UserSessions.Principal principal = sessions.require(authorization, AuthService.ROLE_RESCUE_TEAM);
        if (!principal.subjectId().equals(teamId)) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN,
                    "A rescue account can only manage its assigned team");
        }
    }
}
