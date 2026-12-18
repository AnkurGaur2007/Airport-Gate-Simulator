package com.gateexpectations.strategy;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.score.ScoringConfig;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Only information known at {@code now}: public schedule, revealed ETAs, public docked/completed
 * operations, announced swaps/cancellations/outages, links, current assignments and weights.
 * It never carries hidden truth fields.
 */
public record StrategyView(
        int now,
        Airport airport,
        ScoringConfig config,
        int horizon,
        List<TurnView> unlockedTurns,
        List<DockedView> dockedTurns,
        List<CompletedView> completedTurns,
        List<LinkView> links,
        Map<Integer, String> currentAssignments,
        Set<Integer> announced,
        Set<String> closedOrAnnouncedClosedGates) {

    public StrategyView {
        Objects.requireNonNull(airport, "airport");
        Objects.requireNonNull(config, "config");
        unlockedTurns = List.copyOf(Objects.requireNonNull(unlockedTurns, "unlockedTurns"));
        dockedTurns = List.copyOf(Objects.requireNonNull(dockedTurns, "dockedTurns"));
        completedTurns = List.copyOf(Objects.requireNonNull(completedTurns, "completedTurns"));
        links = List.copyOf(Objects.requireNonNull(links, "links"));
        currentAssignments = Collections.unmodifiableMap(
                new LinkedHashMap<>(Objects.requireNonNull(currentAssignments, "currentAssignments")));
        announced = Collections.unmodifiableSet(
                new LinkedHashSet<>(Objects.requireNonNull(announced, "announced")));
        closedOrAnnouncedClosedGates = Collections.unmodifiableSet(
                new LinkedHashSet<>(Objects.requireNonNull(closedOrAnnouncedClosedGates, "closedOrAnnouncedClosedGates")));
    }
}
