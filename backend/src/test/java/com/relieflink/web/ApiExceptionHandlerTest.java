package com.relieflink.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;

class ApiExceptionHandlerTest {

    @Test
    void disconnectedSseClientDoesNotWriteJsonIntoEventStream() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/events");

        var response = new ApiExceptionHandler()
                .handleDisconnectedClient(new IOException("client closed"), request);

        assertEquals(HttpStatus.NO_CONTENT, response.getStatusCode());
        assertNull(response.getBody());
    }
}
