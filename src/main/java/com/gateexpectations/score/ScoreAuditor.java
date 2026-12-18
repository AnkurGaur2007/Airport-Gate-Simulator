package com.gateexpectations.score;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.sim.Metrics;
import com.gateexpectations.sim.RunResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Independent recomputation of every metric from RunResult raw data and the Airport only. */
public final class ScoreAuditor {
    public record AuditResult(boolean passed, String reason, Metrics recomputed) {
    }

    private ScoreAuditor() {
    }

    public static AuditResult audit(RunResult result, Airport airport) {
        return audit(result, airport, ScoringConfig.v1());
    }

    public static AuditResult audit(RunResult result, Airport airport, ScoringConfig config) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(airport, "airport");
        Objects.requireNonNull(config, "config");

        Map<Integer, RunResult.TurnResult> byId = new HashMap<>();
        for (RunResult.TurnResult turn : result.turns()) {
            byId.put(turn.turnId(), turn);
        }

        double terminalMeters = 0.0;
        double transferMeters = 0.0;
        double delayPaxMin = 0.0;
        int bussed = 0;
        for (RunResult.TurnResult turn : result.turns()) {
            if (!RunResult.COMPLETED.equals(turn.status())) {
                continue;
            }
            double base = turn.remote()
                    ? Airport.REMOTE_WALK_METERS
                    : airport.gateToHome(airport.gate(turn.gate()), turn.homeHall());
            double arrive = base + (turn.international() ? config.borderHallMeters() : 0.0);
            terminalMeters += turn.arrivingPax() * arrive + turn.departingPax() * base;
            delayPaxMin += turn.waitMin() * (turn.arrivingPax() + turn.departingPax());
            if (turn.remote()) {
                bussed += turn.arrivingPax() + turn.departingPax();
            }
        }

        int missed = 0;
        for (RunResult.LinkOutcome link : result.links()) {
            RunResult.TurnResult from = byId.get(link.fromTurn());
            RunResult.TurnResult to = byId.get(link.toTurn());
            if (from == null || to == null
                    || !RunResult.COMPLETED.equals(from.status())
                    || !RunResult.COMPLETED.equals(to.status())) {
                continue;
            }
            double distance = (from.remote() || to.remote())
                    ? Airport.REMOTE_WALK_METERS
                    : airport.gateToGate(airport.gate(from.gate()), airport.gate(to.gate()));
            double walkMin = distance / Airport.WALK_METERS_PER_MINUTE;
            int available = to.pushAt() - from.dockAt() - config.deplaneMinutes();
            double required = walkMin + config.minConnectionBufferMinutes();
            boolean linkMissed = available < required;
            if (linkMissed != link.missed() || Math.abs(distance - link.distanceMeters()) > 1e-6) {
                return new AuditResult(false, "link outcome mismatch for " + link.fromTurn()
                        + "->" + link.toTurn(), null);
            }
            if (linkMissed) {
                missed += link.pax();
            } else {
                transferMeters += link.pax() * distance;
            }
        }

        List<int[]> events = new ArrayList<>();
        for (RunResult.TurnResult turn : result.turns()) {
            if (RunResult.COMPLETED.equals(turn.status()) && turn.dockAt() > turn.trueReadyAt()) {
                events.add(new int[]{turn.trueReadyAt(), 1});
                events.add(new int[]{turn.dockAt(), -1});
            }
        }
        events.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
        int waiting = 0;
        int waitingMax = 0;
        for (int[] event : events) {
            waiting += event[1];
            waitingMax = Math.max(waitingMax, waiting);
        }

        int gateChanges = 0;
        int affected = 0;
        double changeCost = 0.0;
        for (RunResult.ReplanEntry entry : result.replans()) {
            for (RunResult.AssignmentChange change : entry.changes()) {
                if (change.from() != null && change.to() != null
                        && !change.from().equals(change.to()) && change.announced()) {
                    gateChanges++;
                    RunResult.TurnResult turn = byId.get(change.turnId());
                    int pax = turn == null ? 0 : turn.arrivingPax();
                    affected += pax;
                    changeCost += pax * config.gateChangePenalty();
                }
            }
        }

        double totalMeters = terminalMeters + transferMeters;
        double walkKm = totalMeters / 1000.0;
        double walkPaxMin = totalMeters / Airport.WALK_METERS_PER_MINUTE;
        double walkCost = terminalMeters / Airport.WALK_METERS_PER_MINUTE * config.walkWeight();
        double transferCost = transferMeters / Airport.WALK_METERS_PER_MINUTE * config.walkWeight();
        double waitCost = delayPaxMin * config.delayWeight();
        double missedCost = missed * config.missedConnectionPenalty();
        double busCost = bussed * config.busPenalty();
        double total = walkCost + transferCost + waitCost + missedCost + busCost + changeCost;
        HassleComponents hassle = new HassleComponents(walkCost, transferCost, waitCost, missedCost,
                busCost, changeCost, total, total / 1440.0);
        Metrics recomputed = new Metrics(walkKm, walkPaxMin, delayPaxMin, waitingMax, missed, bussed,
                gateChanges, affected, hassle);

        Metrics reported = result.metrics();
        String mismatch = compare(reported, recomputed);
        if (mismatch != null) {
            return new AuditResult(false, mismatch, recomputed);
        }
        return new AuditResult(true, "", recomputed);
    }

    private static String compare(Metrics reported, Metrics recomputed) {
        if (!close(reported.walkKm(), recomputed.walkKm())) {
            return "walkKm reported " + reported.walkKm() + " recomputed " + recomputed.walkKm();
        }
        if (!close(reported.walkPassengerMinutes(), recomputed.walkPassengerMinutes())) {
            return "walkPassengerMinutes reported " + reported.walkPassengerMinutes()
                    + " recomputed " + recomputed.walkPassengerMinutes();
        }
        if (!close(reported.delayPassengerMinutes(), recomputed.delayPassengerMinutes())) {
            return "delayPassengerMinutes reported " + reported.delayPassengerMinutes()
                    + " recomputed " + recomputed.delayPassengerMinutes();
        }
        if (reported.waitingPlanesMax() != recomputed.waitingPlanesMax()) {
            return "waitingPlanesMax reported " + reported.waitingPlanesMax()
                    + " recomputed " + recomputed.waitingPlanesMax();
        }
        if (reported.missedPassengers() != recomputed.missedPassengers()) {
            return "missedPassengers reported " + reported.missedPassengers()
                    + " recomputed " + recomputed.missedPassengers();
        }
        if (reported.bussedPassengers() != recomputed.bussedPassengers()) {
            return "bussedPassengers reported " + reported.bussedPassengers()
                    + " recomputed " + recomputed.bussedPassengers();
        }
        if (reported.gateChanges() != recomputed.gateChanges()) {
            return "gateChanges reported " + reported.gateChanges()
                    + " recomputed " + recomputed.gateChanges();
        }
        if (reported.affectedPassengers() != recomputed.affectedPassengers()) {
            return "affectedPassengers reported " + reported.affectedPassengers()
                    + " recomputed " + recomputed.affectedPassengers();
        }
        HassleComponents a = reported.hassle();
        HassleComponents b = recomputed.hassle();
        if (!close(a.walk(), b.walk())) {
            return "hassle.walk reported " + a.walk() + " recomputed " + b.walk();
        }
        if (!close(a.transferWalk(), b.transferWalk())) {
            return "hassle.transferWalk reported " + a.transferWalk() + " recomputed " + b.transferWalk();
        }
        if (!close(a.waitCost(), b.waitCost())) {
            return "hassle.wait reported " + a.waitCost() + " recomputed " + b.waitCost();
        }
        if (!close(a.missedConnection(), b.missedConnection())) {
            return "hassle.missedConnection reported " + a.missedConnection()
                    + " recomputed " + b.missedConnection();
        }
        if (!close(a.bus(), b.bus())) {
            return "hassle.bus reported " + a.bus() + " recomputed " + b.bus();
        }
        if (!close(a.gateChange(), b.gateChange())) {
            return "hassle.gateChange reported " + a.gateChange() + " recomputed " + b.gateChange();
        }
        if (!close(a.total(), b.total())) {
            return "hassle.total reported " + a.total() + " recomputed " + b.total();
        }
        if (!close(a.personDays(), b.personDays())) {
            return "hassle.personDays reported " + a.personDays() + " recomputed " + b.personDays();
        }
        return null;
    }

    private static boolean close(double a, double b) {
        return Math.abs(a - b) <= 1e-6;
    }
}
