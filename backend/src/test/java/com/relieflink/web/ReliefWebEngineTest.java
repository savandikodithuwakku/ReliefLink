package com.relieflink.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.relieflink.member1_resident.Message;
import com.relieflink.shared.Protocol;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReliefWebEngineTest {

    @Test
    void webAdapterPreservesIncidentAssignmentAndSupplyWorkflows() throws Exception {
        ReliefWebEngine engine = new ReliefWebEngine(new SseEventBus());
        try {
            Message created = engine.handle(Message.of(Protocol.INCIDENT_CREATE)
                    .put("residentId", "RES-001")
                    .put("incidentType", "FLOOD")
                    .put("location", "Galle")
                    .put("severity", "CRITICAL")
                    .put("people", 4)
                    .put("description", "People need assistance"), null, null, false);
            assertEquals("INC-001", created.get("id"));

            Message login = engine.handle(Message.of(Protocol.LOGIN)
                    .put("username", "coordinator").put("password", "relief123"), null, null, true);
            assertEquals("COORDINATOR", login.get("role"));

            assertEquals(Protocol.ACK, engine.handle(Message.of(Protocol.TEAM_REGISTER)
                    .put("teamId", "TEAM-A").put("name", "Alpha Boat Rescue"), null, null, false).type());
            assertEquals(Protocol.ACK, engine.handle(Message.of(Protocol.ASSIGN_TEAM)
                    .put("incidentId", "INC-001").put("teamId", "TEAM-A"),
                    "coordinator", "COORDINATOR", true).type());
            assertEquals(Protocol.ACK, engine.handle(Message.of(Protocol.ASSIGNMENT_ACCEPT)
                    .put("teamId", "TEAM-A").put("incidentId", "INC-001"), null, null, false).type());
            for (String status : List.of("EN_ROUTE", "IN_PROGRESS", "RESOLVED")) {
                assertEquals(Protocol.ACK, engine.handle(Message.of(Protocol.INCIDENT_STATUS)
                        .put("teamId", "TEAM-A").put("incidentId", "INC-001").put("status", status),
                        null, null, false).type());
            }
            assertEquals(Protocol.ACK, engine.handle(Message.of(Protocol.INCIDENT_CLOSE)
                    .put("incidentId", "INC-001"), "coordinator", "COORDINATOR", true).type());

            Message supply = engine.handle(Message.of(Protocol.SUPPLY_REQUEST)
                    .put("residentId", "RES-001").put("item", "WATER")
                    .put("quantity", 10).put("location", "Galle"), null, null, false);
            assertEquals(Protocol.ACK, engine.handle(Message.of(Protocol.SUPPLY_APPROVE)
                    .put("requestId", supply.get("id")), "coordinator", "COORDINATOR", true).type());
            assertEquals(Protocol.ACK, engine.handle(Message.of(Protocol.STOCK_RESERVE)
                    .put("requestId", supply.get("id")), null, null, false).type());

            Map<String, Object> snapshot = engine.snapshot();
            List<?> incidents = (List<?>) snapshot.get("incidents");
            List<?> stock = (List<?>) snapshot.get("inventory");
            assertEquals("CLOSED", ((Map<?, ?>) incidents.get(0)).get("status"));
            assertTrue(stock.stream().map(Map.class::cast)
                    .anyMatch(item -> "WATER".equals(item.get("item")) && Long.valueOf(5).equals(item.get("available"))));
            assertTrue(engine.snapshotEvents().stream()
                    .allMatch(event -> Boolean.TRUE.equals(event.get("snapshot"))));
        } finally {
            engine.close();
        }
    }
}
