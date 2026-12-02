package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.shared.ReliefException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class MessageMaps {

    private MessageMaps() {
    }

    static Map<String, Object> toMap(Message message) {
        Map<String, Object> result = new LinkedHashMap<>();
        message.fields().forEach((key, value) -> result.put(key, convert(value)));
        return result;
    }

    static List<Map<String, Object>> toMaps(List<Message> messages) {
        return messages.stream().map(MessageMaps::toMap).toList();
    }

    static List<Map<String, Object>> nestedList(Message message, String key) {
        return toMaps(message.getList(key));
    }

    static Map<String, Object> decodeNested(Message message, String key) throws ReliefException {
        String encoded = message.get(key);
        return encoded == null ? null : toMap(Message.decode(encoded));
    }

    static Map<String, Object> snapshot(
            List<Message> incidents, List<Message> teams, List<Message> supplies, List<Message> stock) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("incidents", toMaps(incidents));
        result.put("teams", toMaps(teams));
        result.put("supplies", toMaps(supplies));
        result.put("inventory", toMaps(stock));
        return result;
    }

    static Map<String, Object> eventMap(Message event) {
        return toMap(event);
    }

    static List<Map<String, Object>> mutableCopy(List<Map<String, Object>> entries) {
        return new ArrayList<>(entries);
    }

    private static Object convert(String value) {
        if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
            return Boolean.valueOf(value);
        }
        if (value.matches("-?\\d+")) {
            try {
                return Long.valueOf(value);
            } catch (NumberFormatException ignored) {
                return value;
            }
        }
        return value;
    }
}
