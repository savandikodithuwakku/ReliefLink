package com.relieflink.member3_coordinator;
// Coordinator authorization and request handling for the web API.

import com.relieflink.member1_resident.Incident;
import com.relieflink.member1_resident.Message;
import com.relieflink.member1_resident.SupplyRequest;
import com.relieflink.member1_resident.Validation;
import com.relieflink.shared.Protocol;
import com.relieflink.shared.ReliefException;
import com.relieflink.shared.RequestHandler;
import com.relieflink.shared.RequestProcessor;
import com.relieflink.shared.Session;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Maps coordinator API commands to the shared coordination rules. Every privileged
 * command requires an authenticated HTTPS session with the COORDINATOR role.
 */
public class CoordinatorHandler implements RequestHandler {

    private final CoordinationService coordination;
    private final AuthService auth;
    private final Consumer<String> log;

    public CoordinatorHandler(CoordinationService coordination, AuthService auth, Consumer<String> log) {
        this.coordination = coordination;
        this.auth = auth;
        this.log = log;
    }

    @Override
    public Set<String> types() {
        return Set.of(Protocol.LOGIN, Protocol.SNAPSHOT, Protocol.INCIDENT_PRIORITY, Protocol.ASSIGN_TEAM,
                Protocol.INCIDENT_CLOSE, Protocol.SUPPLY_APPROVE, Protocol.SUPPLY_REJECT);
    }

    @Override
    public Message handle(Message r, Session s) throws ReliefException {
        switch (r.type()) {
            case Protocol.LOGIN: {
                if (!s.secure) {
                    throw new ReliefException("LOGIN is only accepted over HTTPS");
                }
                String user = r.require("username");
                String role = auth.login(user, r.require("password"));
                s.user = user;
                s.role = role;
                log.accept("[WEB AUTH] " + user + " logged in with role " + role);
                return RequestProcessor.ack("Welcome " + user).put("role", role);
            }
            case Protocol.SNAPSHOT:
                AuthService.requireLoggedIn(s);
                return coordination.snapshot();
            case Protocol.INCIDENT_PRIORITY: {
                AuthService.requireCoordinator(s);
                Incident inc = coordination.setPriority(r.require("incidentId"),
                        Validation.parseEnum(Incident.Severity.class, r.require("priority"), "priority"));
                log.accept("[WEB AUTH] " + s.user + " set " + inc.id + " priority " + inc.priority);
                return RequestProcessor.ack(inc.id + " priority " + inc.priority + ", status " + inc.status);
            }
            case Protocol.ASSIGN_TEAM: {
                AuthService.requireCoordinator(s);
                Incident inc = coordination.assignTeam(r.require("incidentId"), r.require("teamId"));
                log.accept("[WEB AUTH] " + s.user + " assigned " + inc.id + " to " + inc.assignedTeam);
                return RequestProcessor.ack(inc.id + " offered to " + inc.assignedTeam);
            }
            case Protocol.INCIDENT_CLOSE: {
                AuthService.requireCoordinator(s);
                Incident inc = coordination.closeIncident(r.require("incidentId"));
                log.accept("[WEB AUTH] " + s.user + " closed " + inc.id);
                return RequestProcessor.ack(inc.id + " closed");
            }
            case Protocol.SUPPLY_APPROVE:
            case Protocol.SUPPLY_REJECT: {
                AuthService.requireCoordinator(s);
                SupplyRequest sr = coordination.decideSupply(r.require("requestId"),
                        Protocol.SUPPLY_APPROVE.equals(r.type()));
                log.accept("[WEB AUTH] " + s.user + " " + sr.status + " " + sr.id);
                return RequestProcessor.ack(sr.id + " " + sr.status);
            }
            default:
                throw new ReliefException("Unsupported: " + r.type());
        }
    }
}
