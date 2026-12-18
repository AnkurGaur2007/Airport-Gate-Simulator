package com.gateexpectations.scenario;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Hidden truth, keyed by turn id in ascending order. */
public record ScenarioTruth(Map<Integer, TurnTruth> turns) {
    public ScenarioTruth {
        Objects.requireNonNull(turns, "turns");
        turns = Collections.unmodifiableMap(new LinkedHashMap<>(turns));
    }

    public TurnTruth forTurn(int turnId) {
        TurnTruth truth = turns.get(turnId);
        if (truth == null) {
            throw new IllegalArgumentException("unknown turn in truth: " + turnId);
        }
        return truth;
    }

    public int readyForGate(Turn turn) {
        return forTurn(turn.id()).readyForGate(turn);
    }

    public int trueTurn(Turn turn) {
        return forTurn(turn.id()).trueTurn(turn);
    }

    public int holdMinutes(Turn turn) {
        return forTurn(turn.id()).holdMinutes();
    }
}
