package com.relieflink.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserSessions sessions;

    public AuthController(UserSessions sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/login")
    public Map<String, Object> login(@Valid @RequestBody ApiRequests.LoginRequest request,
                                     HttpServletRequest servletRequest) {
        return sessions.login(request, servletRequest.isSecure());
    }

    @GetMapping("/me")
    public Map<String, Object> me(@RequestHeader(value = "Authorization", required = false) String authorization) {
        return sessions.me(authorization);
    }

    @PostMapping("/logout")
    public Map<String, String> logout(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        sessions.logout(authorization);
        return Map.of("message", "Signed out");
    }
}
