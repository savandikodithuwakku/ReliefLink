package com.relieflink.web;

import com.relieflink.member3_coordinator.AuthService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Applies the same role ownership rules to state snapshots and live browser events. */
final class RoleDataAccess {

    private RoleDataAccess() {
    }

    static Map<String, Object> snapshot(Map<String, Object> source, UserSessions.Principal principal) {
        if (AuthService.ROLE_COORDINATOR.equals(principal.role())) {
            return source;
        }
        Map<String, Object> result = new LinkedHashMap<>(source);
        switch (principal.role()) {
            case AuthService.ROLE_RESIDENT -> {
                result.put("incidents", matching(source, "incidents", "residentId", principal.subjectId()));
                result.put("supplies", matching(source, "supplies", "residentId", principal.subjectId()));
                result.put("teams", List.of());
            }
            case AuthService.ROLE_RESCUE_TEAM -> {
                result.put("incidents", matching(source, "incidents", "assignedTeam", principal.subjectId()));
                result.put("teams", matching(source, "teams", "id", principal.subjectId()));
                result.put("supplies", List.of());
            }
            case AuthService.ROLE_RELIEF_CENTER -> {
                result.put("incidents", List.of());
                result.put("teams", List.of());
                result.put("supplies", visibleSupplyQueue(source));
            }
            default -> throw new IllegalArgumentException("Unknown authenticated role: " + principal.role());
        }
        return result;
    }

    static boolean mayReceive(Map<String, Object> event, UserSessions.Principal principal) {
        String topic = String.valueOf(event.getOrDefault("topic", ""));
        if (AuthService.ROLE_COORDINATOR.equals(principal.role())) {
            return !"alerts".equals(topic) || !"CENTERS".equals(event.get("group"));
        }
        String subject = principal.subjectId();
        return switch (topic) {
            case "incidents" -> switch (principal.role()) {
                case AuthService.ROLE_RESIDENT -> subject.equals(event.get("residentId"));
                case AuthService.ROLE_RESCUE_TEAM -> subject.equals(event.get("assignedTeam"));
                default -> false;
            };
            case "teams" -> AuthService.ROLE_RESCUE_TEAM.equals(principal.role())
                    && subject.equals(event.get("id"));
            case "supplies" -> switch (principal.role()) {
                case AuthService.ROLE_RESIDENT -> subject.equals(event.get("residentId"));
                case AuthService.ROLE_RELIEF_CENTER -> !List.of("PENDING", "REJECTED")
                        .contains(String.valueOf(event.get("status")));
                default -> false;
            };
            case "stock" -> true;
            case "alerts" -> switch (principal.role()) {
                case AuthService.ROLE_RESCUE_TEAM -> subject.equals(event.get("target"))
                        || "TEAMS".equals(event.get("target"));
                case AuthService.ROLE_RELIEF_CENTER -> "RC-GALLE".equals(event.get("target"))
                        || "CENTERS".equals(event.get("target"))
                        || "CENTERS".equals(event.get("group"));
                default -> false;
            };
            default -> false;
        };
    }

    private static List<Map<String, Object>> matching(
            Map<String, Object> source, String collection, String field, String value) {
        Object records = source.get(collection);
        if (!(records instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> filtered = new ArrayList<>();
        for (Object record : list) {
            if (record instanceof Map<?, ?> map && value.equals(map.get(field))) {
                filtered.add(stringMap(map));
            }
        }
        return filtered;
    }

    private static List<Map<String, Object>> visibleSupplyQueue(Map<String, Object> source) {
        Object records = source.get("supplies");
        if (!(records instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> filtered = new ArrayList<>();
        for (Object record : list) {
            if (record instanceof Map<?, ?> map
                    && !List.of("PENDING", "REJECTED").contains(String.valueOf(map.get("status")))) {
                filtered.add(stringMap(map));
            }
        }
        return filtered;
    }

    private static Map<String, Object> stringMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }
}
