package com.relieflink.shared;
// OWNER: SHARED - integration layer (all members; Member 5 leads integration)

/**
 * Shared internal request types and live-event topics used by the web backend.
 */
public final class Protocol {

    private Protocol() {
    }

    // ---- Generic responses ----
    public static final String ACK = "ACK";
    public static final String ERROR = "ERROR";
    public static final String SNAPSHOT = "SNAPSHOT";

    // ---- Resident ----
    public static final String INCIDENT_CREATE = "INCIDENT_CREATE";
    public static final String SUPPLY_REQUEST = "SUPPLY_REQUEST";
    public static final String MY_REQUESTS = "MY_REQUESTS";

    // ---- Rescue team ----
    public static final String TEAM_REGISTER = "TEAM_REGISTER";
    public static final String TEAM_AVAILABLE = "TEAM_AVAILABLE";
    public static final String MY_ASSIGNMENT = "MY_ASSIGNMENT";
    public static final String ASSIGNMENT_OFFER = "ASSIGNMENT_OFFER";
    public static final String ASSIGNMENT_ACCEPT = "ASSIGNMENT_ACCEPT";
    public static final String ASSIGNMENT_REJECT = "ASSIGNMENT_REJECT";
    public static final String INCIDENT_STATUS = "INCIDENT_STATUS";

    // ---- Coordinator ----
    public static final String LOGIN = "LOGIN";
    public static final String INCIDENT_PRIORITY = "INCIDENT_PRIORITY";
    public static final String ASSIGN_TEAM = "ASSIGN_TEAM";
    public static final String INCIDENT_CLOSE = "INCIDENT_CLOSE";
    public static final String SUPPLY_APPROVE = "SUPPLY_APPROVE";
    public static final String SUPPLY_REJECT = "SUPPLY_REJECT";

    // ---- Relief center / inventory ----
    public static final String INVENTORY_LIST = "INVENTORY_LIST";
    public static final String SUPPLY_LIST = "SUPPLY_LIST";
    public static final String STOCK_RESERVE = "STOCK_RESERVE";
    public static final String STOCK_RESERVE_BATCH = "STOCK_RESERVE_BATCH";
    public static final String SUPPLY_STATUS = "SUPPLY_STATUS";
    public static final String STOCK_ADD = "STOCK_ADD";
    public static final String STOCK_LOW = "STOCK_LOW";

    // ---- Shared ----
    public static final String ALERT = "ALERT";

    // ---- Live event stream ----
    public static final String EVENT = "EVENT";
    public static final String SNAPSHOT_END = "SNAPSHOT_END";

    public static final String TOPIC_INCIDENTS = "incidents";
    public static final String TOPIC_TEAMS = "teams";
    public static final String TOPIC_SUPPLIES = "supplies";
    public static final String TOPIC_STOCK = "stock";
    public static final String TOPIC_ALERTS = "alerts";

    // ---- Alert audiences ----
    public static final String GROUP_TEAMS = "TEAMS";
    public static final String GROUP_COORDINATORS = "COORDINATORS";
    public static final String GROUP_CENTERS = "CENTERS";
}
