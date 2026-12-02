package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.shared.Protocol;

final class WebEvents {

    private WebEvents() {
    }

    static Message event(String topic, Message entity) {
        Message event = Message.of(Protocol.EVENT).put("topic", topic).put("kind", entity.type());
        entity.fields().forEach((key, value) -> {
            if (!"type".equals(key)) {
                event.put(key, value);
            }
        });
        return event;
    }
}
