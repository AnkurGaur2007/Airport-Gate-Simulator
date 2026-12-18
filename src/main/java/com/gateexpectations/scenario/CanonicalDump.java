package com.gateexpectations.scenario;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Stable, locale-independent text for hashing a scenario and its hidden truth. */
public final class CanonicalDump {
    private CanonicalDump() {
    }

    public static String scenario(Scenario s) {
        StringBuilder out = new StringBuilder();
        out.append("scenario|v1\n");
        out.append("meta|").append(s.presetId()).append('|').append(s.presetName()).append('|').append(s.seed()).append('\n');
        for (Turn t : s.turns()) {
            out.append("turn|").append(t.id()).append('|').append(t.airline().code()).append('|')
                    .append(t.type().code()).append('|').append(t.sizeClass()).append('|')
                    .append(t.international() ? 1 : 0).append('|').append(t.inboundNo()).append('|')
                    .append(t.outboundNo()).append('|').append(t.origin()).append('|')
                    .append(t.destination()).append('|').append(t.scheduledArr()).append('|')
                    .append(t.scheduledDep()).append('|').append(t.arrivingPax()).append('|')
                    .append(t.departingPax()).append('|').append(t.homeHall()).append('\n');
        }
        for (Link l : s.links()) {
            out.append("link|").append(l.fromTurn()).append('|').append(l.toTurn()).append('|').append(l.pax()).append('\n');
        }
        for (EtaUpdate u : s.etaUpdates()) {
            out.append("eta|").append(u.turnId()).append('|').append(u.sequence()).append('|')
                    .append(u.knownAt()).append('|').append(u.eta()).append('\n');
        }
        for (WeatherWindow w : s.weatherWindows()) {
            out.append("weather|").append(w.kind()).append('|').append(w.start()).append('|')
                    .append(w.end()).append('|').append(w.announcedAt()).append('\n');
        }
        for (GateOutage o : s.gateOutages()) {
            out.append("outage|").append(o.gateId()).append('|').append(o.start()).append('|')
                    .append(o.end()).append('|').append(o.announcedAt()).append('\n');
        }
        for (AircraftSwap sw : s.aircraftSwaps()) {
            out.append("swap|").append(sw.turnId()).append('|').append(sw.oldType().code()).append('|')
                    .append(sw.oldSizeClass()).append('|').append(sw.newType().code()).append('|')
                    .append(sw.newSizeClass()).append('|').append(sw.announcedAt()).append('|')
                    .append(sw.oldScheduledDep()).append('|').append(sw.oldArrivingPax()).append('|')
                    .append(sw.oldDepartingPax()).append('\n');
        }
        for (Cancellation c : s.cancellations()) {
            out.append("cancel|").append(c.turnId()).append('|').append(c.announcedAt()).append('\n');
        }
        return out.toString();
    }

    public static String truth(Scenario s, ScenarioTruth truth) {
        StringBuilder out = new StringBuilder();
        out.append("truth|v1\n");
        for (Turn t : s.turns()) {
            TurnTruth tt = truth.forTurn(t.id());
            out.append("turn|").append(t.id()).append('|').append(tt.delayMinutes()).append('|')
                    .append(tt.taxiInMinutes()).append('|').append(tt.overrunMinutes()).append('|')
                    .append(tt.holdMinutes()).append('|').append(tt.weatherExtraMinutes()).append('|')
                    .append(tt.readyForGate(t)).append('|').append(tt.trueTurn(t)).append('\n');
        }
        return out.toString();
    }

    public static String combined(Scenario s, ScenarioTruth truth) {
        return scenario(s) + "truth-section\n" + truth(s, truth);
    }

    public static String sha256(GeneratedScenario generated) {
        return sha256(combined(generated.scenario(), generated.truth()));
    }

    public static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
