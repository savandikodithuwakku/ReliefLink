package com.relieflink.member2_rescue;
// Rescue team domain model for the web application.

import com.relieflink.member1_resident.Message;

/** A rescue team with its current assignment and availability. */
public class RescueTeam {

    public enum Availability { AVAILABLE, BUSY, OFFLINE }

    public String id;
    public String name;
    public Availability availability = Availability.OFFLINE;
    public String offeredIncident;   // assignment offered but not yet accepted
    public String assignedIncident;  // assignment accepted and in progress
    public long updatedAt;

    public Message toMessage() {
        return Message.of("TEAM")
                .put("id", id)
                .put("name", name)
                .put("availability", availability)
                .put("offeredIncident", offeredIncident == null ? "" : offeredIncident)
                .put("assignedIncident", assignedIncident == null ? "" : assignedIncident)
                .put("updatedAt", updatedAt);
    }
}
