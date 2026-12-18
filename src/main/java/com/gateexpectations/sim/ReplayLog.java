package com.gateexpectations.sim;

import com.gateexpectations.scenario.Scenario;
import com.gateexpectations.scenario.Turn;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Human-readable event log built from a RunResult and its scenario. */
public final class ReplayLog {
    private ReplayLog() {
    }

    public static List<String> lines(RunResult result, Scenario scenario) {
        Map<Integer, Turn> turns = new HashMap<>();
        for (Turn turn : scenario.turns()) {
            turns.put(turn.id(), turn);
        }
        List<Event> events = new ArrayList<>();
        for (RunResult.TurnResult tr : result.turns()) {
            if (!RunResult.COMPLETED.equals(tr.status())) {
                continue;
            }
            Turn turn = turns.get(tr.turnId());
            String flight = turn == null ? "?" : turn.inboundNo() + "/" + turn.outboundNo();
            events.add(new Event(tr.trueReadyAt(), 0, tr.turnId(), String.format(Locale.ROOT,
                    "t=%4d READY     turn=%d flight=%s type=%s pax=%d+%d",
                    tr.trueReadyAt(), tr.turnId(), flight, tr.type(), tr.arrivingPax(), tr.departingPax())));
            if (tr.dockAt() > tr.trueReadyAt()) {
                events.add(new Event(tr.trueReadyAt(), 1, tr.turnId(), String.format(Locale.ROOT,
                        "t=%4d WAIT      turn=%d waited=%d min for gate",
                        tr.trueReadyAt(), tr.turnId(), tr.dockAt() - tr.trueReadyAt())));
            }
            events.add(new Event(tr.dockAt(), 3, tr.turnId(), String.format(Locale.ROOT,
                    "t=%4d DOCK      turn=%d gate=%s wait=%d%s",
                    tr.dockAt(), tr.turnId(), tr.gate(), tr.waitMin(),
                    tr.forcedRemote() ? " forced-remote" : "")));
            events.add(new Event(tr.pushAt(), 4, tr.turnId(), String.format(Locale.ROOT,
                    "t=%4d PUSHBACK  turn=%d gate=%s",
                    tr.pushAt(), tr.turnId(), tr.gate())));
        }
        for (RunResult.ReplanEntry entry : result.replans()) {
            StringBuilder changes = new StringBuilder();
            for (RunResult.AssignmentChange change : entry.changes()) {
                if (changes.length() > 0) {
                    changes.append(", ");
                }
                changes.append(change.turnId()).append(':').append(change.from()).append("->")
                        .append(change.to()).append(change.announced() ? "(announced)" : "");
            }
            if (changes.length() == 0) {
                changes.append("(none)");
            }
            int turnKey = entry.changes().isEmpty() ? Integer.MAX_VALUE : entry.changes().get(0).turnId();
            events.add(new Event(entry.time(), 2, turnKey, String.format(Locale.ROOT,
                    "t=%4d REPLAN    reasons=%s changes=%s",
                    entry.time(), String.join(",", entry.reasons()), changes)));
        }
        events.sort(Comparator.comparingInt(Event::time)
                .thenComparingInt(Event::priority).thenComparingInt(Event::turnKey));
        List<String> lines = new ArrayList<>();
        for (Event event : events) {
            lines.add(event.text());
        }
        return lines;
    }

    private record Event(int time, int priority, int turnKey, String text) {
    }
}
