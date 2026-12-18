package com.gateexpectations.sim;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Map;

/** SHA-256 digest of a RunResult excluding timings (runMs varies). */
public final class RunDigest {
    private RunDigest() {
    }

    public static String hash(RunResult result) {
        StringBuilder sb = new StringBuilder();
        sb.append(result.presetId()).append('|').append(result.presetName()).append('|')
                .append(result.seed()).append('|').append(result.strategyId()).append('|')
                .append(result.scoringVersion()).append('\n');
        for (RunResult.TurnResult t : result.turns()) {
            sb.append("T|").append(t.turnId()).append('|').append(t.type()).append('|')
                    .append(t.sizeClass()).append('|').append(t.international()).append('|')
                    .append(t.homeHall()).append('|').append(t.scheduledArr()).append('|')
                    .append(t.scheduledDep()).append('|').append(t.trueReadyAt()).append('|')
                    .append(t.dockAt()).append('|').append(t.pushAt()).append('|')
                    .append(t.waitMin()).append('|').append(t.gate()).append('|')
                    .append(t.remote()).append('|').append(t.forcedRemote()).append('|')
                    .append(t.status()).append('|').append(t.arrivingPax()).append('|')
                    .append(t.departingPax()).append('|').append(t.trueTurnMinutes()).append('|')
                    .append(t.clearanceMinutes()).append('\n');
        }
        for (RunResult.LinkOutcome l : result.links()) {
            sb.append("L|").append(l.fromTurn()).append('|').append(l.toTurn()).append('|')
                    .append(l.pax()).append('|').append(l.missed()).append('|')
                    .append(String.format(Locale.ROOT, "%.6f", l.walkMinutes())).append('|')
                    .append(String.format(Locale.ROOT, "%.6f", l.distanceMeters())).append('\n');
        }
        for (RunResult.ReplanEntry r : result.replans()) {
            sb.append("R|").append(r.time()).append('|').append(String.join(",", r.reasons()));
            for (RunResult.AssignmentChange c : r.changes()) {
                sb.append("|C|").append(c.turnId()).append('|').append(c.from()).append('|')
                        .append(c.to()).append('|').append(c.announced());
            }
            sb.append('\n');
        }
        for (Map.Entry<String, Integer> e : result.occupancyMinutes().entrySet()) {
            sb.append("O|").append(e.getKey()).append('|').append(e.getValue()).append('\n');
        }
        Metrics m = result.metrics();
        sb.append("M|").append(String.format(Locale.ROOT, "%.9f", m.walkKm())).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.walkPassengerMinutes())).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.delayPassengerMinutes())).append('|')
                .append(m.waitingPlanesMax()).append('|').append(m.missedPassengers()).append('|')
                .append(m.bussedPassengers()).append('|').append(m.gateChanges()).append('|')
                .append(m.affectedPassengers()).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.hassle().walk())).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.hassle().transferWalk())).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.hassle().waitCost())).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.hassle().missedConnection())).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.hassle().bus())).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.hassle().gateChange())).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.hassle().total())).append('|')
                .append(String.format(Locale.ROOT, "%.9f", m.hassle().personDays())).append('\n');
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : bytes) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
