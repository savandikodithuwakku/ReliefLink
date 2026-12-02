package com.relieflink.member3_coordinator;
// Shared role authentication and authorization for the web API.

import com.relieflink.shared.ReliefException;
import com.relieflink.shared.Session;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Login and role check for the web API. HTTPS protects the connection; this class decides
 * WHO is allowed to do privileged actions. Passwords are stored as salted SHA-256.
 *
 * Demo accounts:
 *   resident    / resident123 -> RESIDENT
 *   rescue      / team123     -> RESCUE_TEAM
 *   coordinator / relief123   -> COORDINATOR
 *   center      / center123   -> RELIEF_CENTER
 */
public class AuthService {

    public static final String ROLE_RESIDENT = "RESIDENT";
    public static final String ROLE_RESCUE_TEAM = "RESCUE_TEAM";
    public static final String ROLE_COORDINATOR = "COORDINATOR";
    public static final String ROLE_RELIEF_CENTER = "RELIEF_CENTER";

    private record Account(byte[] salt, byte[] hash, String role) {
    }

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public AuthService() {
        addUser("resident", "resident123", ROLE_RESIDENT);
        addUser("rescue", "team123", ROLE_RESCUE_TEAM);
        addUser("coordinator", "relief123", ROLE_COORDINATOR);
        addUser("center", "center123", ROLE_RELIEF_CENTER);
    }

    public final void addUser(String user, String password, String role) {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        accounts.put(user, new Account(salt, hash(salt, password), role));
    }

    /** @return the user's role */
    public String login(String user, String password) throws ReliefException {
        Account a = user == null ? null : accounts.get(user);
        if (a == null || password == null || !MessageDigest.isEqual(a.hash(), hash(a.salt(), password))) {
            throw new ReliefException("Invalid username or password");
        }
        return a.role();
    }

    /** The request must be secure and logged in (any role). */
    public static void requireLoggedIn(Session s) throws ReliefException {
        if (!s.secure || s.role == null) {
            throw new ReliefException("FORBIDDEN: sign in over HTTPS first");
        }
    }

    /** Authorization: HTTPS alone is not enough, the user must also have the COORDINATOR role. */
    public static void requireCoordinator(Session s) throws ReliefException {
        if (!s.secure) {
            throw new ReliefException("FORBIDDEN: coordinator actions are only accepted over HTTPS");
        }
        if (!ROLE_COORDINATOR.equals(s.role)) {
            throw new ReliefException("FORBIDDEN: user '" + s.user + "' does not have the COORDINATOR role");
        }
    }

    private static byte[] hash(byte[] salt, String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            return md.digest(password.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
