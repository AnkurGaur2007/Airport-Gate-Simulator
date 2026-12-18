package com.gateexpectations.sim;

import com.gateexpectations.layout.Hall;
import com.gateexpectations.model.AircraftType;
import com.gateexpectations.model.SizeClass;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Raw result of one simulated day plus reported metrics and timings. */
public record RunResult(
        String presetId,
        String presetName,
        int seed,
        String strategyId,
        String scoringVersion,
        List<TurnResult> turns,
        List<LinkOutcome> links,
        List<ReplanEntry> replans,
        Map<String, Integer> occupancyMinutes,
        Metrics metrics,
        Timings timings) {

    public static final String COMPLETED = "COMPLETED";
    public static final String CANCELLED = "CANCELLED";

    public RunResult {
        Objects.requireNonNull(presetId, "presetId");
        Objects.requireNonNull(presetName, "presetName");
        Objects.requireNonNull(strategyId, "strategyId");
        Objects.requireNonNull(scoringVersion, "scoringVersion");
        turns = List.copyOf(Objects.requireNonNull(turns, "turns"));
        links = List.copyOf(Objects.requireNonNull(links, "links"));
        replans = List.copyOf(Objects.requireNonNull(replans, "replans"));
        occupancyMinutes = Collections.unmodifiableMap(
                new LinkedHashMap<>(Objects.requireNonNull(occupancyMinutes, "occupancyMinutes")));
        Objects.requireNonNull(metrics, "metrics");
        Objects.requireNonNull(timings, "timings");
    }

    public record TurnResult(
            int turnId,
            AircraftType type,
            SizeClass sizeClass,
            boolean international,
            Hall homeHall,
            int scheduledArr,
            int scheduledDep,
            int trueReadyAt,
            int dockAt,
            int pushAt,
            int waitMin,
            String gate,
            boolean remote,
            boolean forcedRemote,
            String status,
            int arrivingPax,
            int departingPax,
            int trueTurnMinutes,
            int clearanceMinutes) {
    }

    public record LinkOutcome(
            int fromTurn,
            int toTurn,
            int pax,
            boolean missed,
            double walkMinutes,
            double distanceMeters) {
    }

    public record ReplanEntry(int time, List<String> reasons, List<AssignmentChange> changes) {
        public ReplanEntry {
            reasons = List.copyOf(Objects.requireNonNull(reasons, "reasons"));
            changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
        }
    }

    public record AssignmentChange(int turnId, String from, String to, boolean announced) {
    }

    public record Timings(long runMs, int windowsExact, int windowsShrunk, long dpStates) {
    }
}
