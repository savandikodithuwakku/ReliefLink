package com.relieflink.shared;
// OWNER: SHARED - integration layer (all members; Member 5 leads integration)


/** Per-request domain context: transport security and the authenticated user. */
public class Session {

    public final boolean secure;
    public volatile String user;
    public volatile String role;

    public Session(boolean secure) {
        this.secure = secure;
    }

    public String describe() {
        return (secure ? "HTTPS" : "HTTP") + (user != null ? " user=" + user : "");
    }
}
