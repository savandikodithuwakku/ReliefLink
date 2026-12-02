package com.relieflink.web;

import com.relieflink.member1_resident.Message;
import com.relieflink.member3_coordinator.AuthService;
import com.relieflink.shared.Protocol;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UserSessions {

    private static final long SESSION_LIFETIME_MS = 8 * 60 * 60 * 1000L;
    private static final Map<String, AccountProfile> PROFILES = Map.of(
            "resident", new AccountProfile(AuthService.ROLE_RESIDENT, "RES-001", "Resident"),
            "rescue", new AccountProfile(AuthService.ROLE_RESCUE_TEAM, "TEAM-A", "Alpha Boat Rescue"),
            "coordinator", new AccountProfile(AuthService.ROLE_COORDINATOR, "COORDINATOR", "Coordinator"),
            "center", new AccountProfile(AuthService.ROLE_RELIEF_CENTER, "RC-GALLE", "Galle Relief Center"));

    private record AccountProfile(String role, String subjectId, String displayName) {
    }

    public record Principal(String username, String role, String subjectId, String displayName, long expiresAt) {
    }

    private final Map<String, Principal> principals = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final ReliefWebEngine engine;

    public UserSessions(ReliefWebEngine engine) {
        this.engine = engine;
    }

    public Map<String, Object> login(ApiRequests.LoginRequest request, boolean secure) {
        if (!secure) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Sign in requires HTTPS");
        }
        Message login = Message.of(Protocol.LOGIN)
                .put("username", request.username())
                .put("password", request.password());
        Message response = "coordinator".equals(request.username())
                ? engine.handleTls(login, request.username(), AuthService.ROLE_COORDINATOR)
                : engine.handle(login, null, null, true);
        AccountProfile profile = PROFILES.get(request.username());
        if (Protocol.ERROR.equals(response.type()) || profile == null || !profile.role().equals(response.get("role"))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid username or password");
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Principal principal = new Principal(request.username(), profile.role(), profile.subjectId(),
                profile.displayName(), System.currentTimeMillis() + SESSION_LIFETIME_MS);
        principals.put(token, principal);
        return sessionMap(token, principal);
    }

    public Principal require(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in required");
        }
        String token = authorization.substring("Bearer ".length()).trim();
        Principal principal = principals.get(token);
        if (principal == null || principal.expiresAt() <= System.currentTimeMillis()) {
            principals.remove(token);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session expired; sign in again");
        }
        return principal;
    }

    public Principal requireToken(String token) {
        return require(token == null ? null : "Bearer " + token);
    }

    public Principal require(String authorization, String role) {
        Principal principal = require(authorization);
        if (!role.equals(principal.role())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This account does not have permission for this action");
        }
        return principal;
    }

    public Map<String, Object> me(String authorization) {
        String token = tokenFrom(authorization);
        return sessionMap(token, require(authorization));
    }

    public void logout(String authorization) {
        principals.remove(tokenFrom(authorization));
    }

    public Message handle(String authorization, Message request) {
        Principal principal = require(authorization);
        return dispatch(principal, request);
    }

    public Message handle(String authorization, String role, Message request) {
        Principal principal = require(authorization, role);
        return dispatch(principal, request);
    }

    public Message handleTcp(String authorization, String role, Message request) {
        Principal principal = require(authorization, role);
        return engine.handleTcp(request, principal.username(), principal.role());
    }

    private Message dispatch(Principal principal, Message request) {
        if (AuthService.ROLE_COORDINATOR.equals(principal.role())) {
            return engine.handleTls(request, principal.username(), principal.role());
        }
        return engine.handle(request, principal.username(), principal.role(), true);
    }

    private static String tokenFrom(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in required");
        }
        return authorization.substring("Bearer ".length()).trim();
    }

    private static Map<String, Object> sessionMap(String token, Principal principal) {
        return Map.of(
                "token", token,
                "username", principal.username(),
                "role", principal.role(),
                "subjectId", principal.subjectId(),
                "displayName", principal.displayName());
    }
}
