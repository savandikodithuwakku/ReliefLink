package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.member3_coordinator.AuthService;
import com.relieflink.shared.Protocol;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class InventoryController {

    private final ReliefWebEngine engine;
    private final UserSessions sessions;

    public InventoryController(ReliefWebEngine engine, UserSessions sessions) {
        this.engine = engine;
        this.sessions = sessions;
    }

    @GetMapping("/inventory")
    public Map<String, Object> inventory(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        sessions.require(authorization);
        return Map.of("inventory", engine.snapshot().get("inventory"));
    }

    @PostMapping("/inventory/reservations")
    public Map<String, Object> reserve(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody ApiRequests.ReserveRequest request) {
        return ApiResponses.from(sessions.handleTcp(authorization, AuthService.ROLE_RELIEF_CENTER,
                Message.of(Protocol.STOCK_RESERVE).put("requestId", request.requestId())));
    }

    @PostMapping("/inventory/reservations/batch")
    public Map<String, Object> reserveBatch(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody ApiRequests.BatchReserveRequest request) {
        Message response = sessions.handleTcp(authorization, AuthService.ROLE_RELIEF_CENTER,
                Message.of(Protocol.STOCK_RESERVE_BATCH).put("requestIds", String.join(",", request.requestIds())));
        Map<String, Object> result = ApiResponses.from(response);
        result.put("results", MessageMaps.nestedList(response, "results"));
        return result;
    }

    @PostMapping("/inventory/restock")
    public Map<String, Object> restock(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody ApiRequests.RestockRequest request) {
        return ApiResponses.from(sessions.handleTcp(authorization, AuthService.ROLE_RELIEF_CENTER,
                Message.of(Protocol.STOCK_ADD).put("item", request.item()).put("quantity", request.quantity())));
    }

    @PutMapping("/supplies/{requestId}/status")
    public Map<String, Object> supplyStatus(
                                            @RequestHeader(value = "Authorization", required = false) String authorization,
                                            @PathVariable String requestId,
                                            @Valid @RequestBody ApiRequests.SupplyStatusRequest request) {
            return ApiResponses.from(sessions.handleTcp(authorization, AuthService.ROLE_RELIEF_CENTER,
                Message.of(Protocol.SUPPLY_STATUS).put("requestId", requestId).put("status", request.status())));
    }
}
