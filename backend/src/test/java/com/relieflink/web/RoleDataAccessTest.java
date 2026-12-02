package com.relieflink.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RoleDataAccessTest {

    @Test
    void snapshotsAndLiveEventsRespectRoleOwnership() {
        Map<String, Object> state = Map.of(
                "incidents", List.of(
                        Map.of("id", "INC-1", "residentId", "RES-001", "assignedTeam", "TEAM-A"),
                        Map.of("id", "INC-2", "residentId", "RES-999", "assignedTeam", "TEAM-B")),
                "teams", List.of(Map.of("id", "TEAM-A"), Map.of("id", "TEAM-B")),
                "supplies", List.of(
                        Map.of("id", "SUP-1", "residentId", "RES-001", "status", "PENDING"),
                        Map.of("id", "SUP-2", "residentId", "RES-999", "status", "APPROVED")),
                "inventory", List.of(Map.of("item", "WATER", "available", 15)));

        UserSessions.Principal resident = principal("RESIDENT", "RES-001");
        Map<String, Object> residentState = RoleDataAccess.snapshot(state, resident);
        assertEquals(1, ((List<?>) residentState.get("incidents")).size());
        assertEquals(1, ((List<?>) residentState.get("supplies")).size());
        assertFalse(RoleDataAccess.mayReceive(
                Map.of("topic", "incidents", "residentId", "RES-999"), resident));

        UserSessions.Principal center = principal("RELIEF_CENTER", "RC-GALLE");
        Map<String, Object> centerState = RoleDataAccess.snapshot(state, center);
        assertTrue(((List<?>) centerState.get("incidents")).isEmpty());
        assertEquals("SUP-2", ((Map<?, ?>) ((List<?>) centerState.get("supplies")).get(0)).get("id"));
        assertFalse(RoleDataAccess.mayReceive(
                Map.of("topic", "supplies", "status", "PENDING"), center));
        assertTrue(RoleDataAccess.mayReceive(
                Map.of("topic", "supplies", "status", "APPROVED"), center));

        UserSessions.Principal rescue = principal("RESCUE_TEAM", "TEAM-A");
        Map<String, Object> rescueState = RoleDataAccess.snapshot(state, rescue);
        assertEquals("INC-1", ((Map<?, ?>) ((List<?>) rescueState.get("incidents")).get(0)).get("id"));
        assertEquals("TEAM-A", ((Map<?, ?>) ((List<?>) rescueState.get("teams")).get(0)).get("id"));

        UserSessions.Principal coordinator = principal("COORDINATOR", "coordinator");
        assertTrue(RoleDataAccess.mayReceive(
                Map.of("topic", "alerts", "group", "COORDINATORS"), coordinator));
        assertFalse(RoleDataAccess.mayReceive(
                Map.of("topic", "alerts", "group", "CENTERS"), coordinator));
        assertTrue(RoleDataAccess.mayReceive(
                Map.of("topic", "alerts", "group", "CENTERS"), center));
        assertFalse(RoleDataAccess.mayReceive(
                Map.of("topic", "alerts", "group", "COORDINATORS"), center));
    }

    private static UserSessions.Principal principal(String role, String subjectId) {
        return new UserSessions.Principal("test", role, subjectId, "Test user", Long.MAX_VALUE);
    }
}
