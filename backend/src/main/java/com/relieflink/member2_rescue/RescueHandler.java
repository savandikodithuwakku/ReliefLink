package com.relieflink.member2_rescue;
// Rescue-team domain request handling for the web API.

import com.relieflink.member1_resident.Incident;
import com.relieflink.member1_resident.Message;
import com.relieflink.member1_resident.Validation;
import com.relieflink.shared.Protocol;
import com.relieflink.shared.ReliefException;
import com.relieflink.shared.RequestHandler;
import com.relieflink.shared.RequestProcessor;
import com.relieflink.shared.Session;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Maps authenticated rescue-team API requests to the shared dispatch rules.
 */
public class RescueHandler implements RequestHandler {

    private final DispatchService dispatch;
    private final Consumer<String> log;

    public RescueHandler(DispatchService dispatch, Consumer<String> log) {
        this.dispatch = dispatch;
        this.log = log;
    }

    @Override
    public Set<String> types() {
        return Set.of(Protocol.TEAM_REGISTER, Protocol.TEAM_AVAILABLE, Protocol.MY_ASSIGNMENT,
                Protocol.ASSIGNMENT_ACCEPT, Protocol.ASSIGNMENT_REJECT, Protocol.INCIDENT_STATUS);
    }

    @Override
    public Message handle(Message r, Session s) throws ReliefException {
        switch (r.type()) {
            case Protocol.TEAM_REGISTER: {
                RescueTeam t = dispatch.registerTeam(r.require("teamId"), r.get("name"));
                log.accept("Team " + t.id + " registered as " + s.user);
                return RequestProcessor.ack(t.id + " registered").put("availability", t.availability);
            }
            case Protocol.TEAM_AVAILABLE: {
                RescueTeam t = dispatch.setAvailability(r.require("teamId"),
                        Validation.parseEnum(RescueTeam.Availability.class, r.require("availability"), "availability"));
                return RequestProcessor.ack(t.id + " is now " + t.availability);
            }
            case Protocol.MY_ASSIGNMENT:
                return dispatch.assignmentFor(r.require("teamId")).put("type", Protocol.ACK);
            case Protocol.ASSIGNMENT_ACCEPT: {
                Incident inc = dispatch.accept(r.require("teamId"), r.require("incidentId"));
                log.accept(r.get("teamId") + " accepted " + inc.id);
                return RequestProcessor.ack(r.get("teamId") + " accepted " + inc.id);
            }
            case Protocol.ASSIGNMENT_REJECT: {
                Incident inc = dispatch.reject(r.require("teamId"), r.require("incidentId"));
                log.accept(r.get("teamId") + " rejected " + inc.id);
                return RequestProcessor.ack(r.get("teamId") + " rejected " + inc.id);
            }
            case Protocol.INCIDENT_STATUS: {
                Incident inc = dispatch.updateProgress(r.require("teamId"), r.require("incidentId"),
                        Validation.parseEnum(Incident.Status.class, r.require("status"), "status"));
                log.accept(inc.id + " -> " + inc.status + " by " + r.get("teamId"));
                return RequestProcessor.ack(inc.id + " is now " + inc.status);
            }
            default:
                throw new ReliefException("Unsupported: " + r.type());
        }
    }
}
