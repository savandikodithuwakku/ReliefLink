package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.shared.Protocol;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class ApiResponses {

    private ApiResponses() {
    }

    static java.util.Map<String, Object> from(Message response) {
        if (Protocol.ERROR.equals(response.type())) {
            String message = response.get("message", "Request failed");
            HttpStatus status = message.startsWith("FORBIDDEN:")
                    ? HttpStatus.FORBIDDEN : HttpStatus.BAD_REQUEST;
            throw new ResponseStatusException(status, message);
        }
        return MessageMaps.toMap(response);
    }
}
