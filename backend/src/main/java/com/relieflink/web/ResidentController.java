package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.member3_coordinator.AuthService;
import com.relieflink.shared.Protocol;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/resident")
public class ResidentController {

    private final UserSessions sessions;

    public ResidentController(UserSessions sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/incidents")
    public Map<String, Object> createIncident(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody ApiRequests.IncidentRequest request) {
        UserSessions.Principal principal = sessions.require(authorization, AuthService.ROLE_RESIDENT);
        return ApiResponses.from(sessions.handleTcp(authorization, AuthService.ROLE_RESIDENT,
                Message.of(Protocol.INCIDENT_CREATE)
                .put("residentId", principal.subjectId())
                .put("incidentType", request.incidentType())
                .put("location", request.location())
                .put("severity", request.severity())
                .put("people", request.people())
                .put("description", request.description())));
    }

    @PostMapping("/supplies")
    public Map<String, Object> createSupply(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody ApiRequests.SupplyRequest request) {
        UserSessions.Principal principal = sessions.require(authorization, AuthService.ROLE_RESIDENT);
        return ApiResponses.from(sessions.handleTcp(authorization, AuthService.ROLE_RESIDENT,
                Message.of(Protocol.SUPPLY_REQUEST)
                .put("residentId", principal.subjectId())
                .put("item", request.item())
                .put("quantity", request.quantity())
                .put("location", request.location())));
    }

    @GetMapping("/requests")
    public Map<String, Object> requests(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        UserSessions.Principal principal = sessions.require(authorization, AuthService.ROLE_RESIDENT);
        Message response = sessions.handle(authorization, AuthService.ROLE_RESIDENT,
                Message.of(Protocol.MY_REQUESTS).put("residentId", principal.subjectId()));
        Map<String, Object> result = ApiResponses.from(response);
        result.put("incidents", MessageMaps.nestedList(response, "incidents"));
        result.put("supplies", MessageMaps.nestedList(response, "supplies"));
        return result;
    }
}
