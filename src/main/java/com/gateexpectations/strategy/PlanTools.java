package com.gateexpectations.strategy;

import com.gateexpectations.layout.Airport;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared planning helpers for Greedy, DP and Static. */
final class PlanTools {
    private PlanTools() {
    }

    record Choice(String gate, double cost) {
    }

    record GreedyPlan(Map<Integer, String> assignments, Map<Integer, CostModel.Use> uses,
                      Map<String, Integer> freeAt, double cost) {
    }

    /** Unlocked turns within the horizon, plus any currently assigned unlocked turn. */
    static List<TurnView> scopeTurns(StrategyView view) {
        List<TurnView> scope = new ArrayList<>();
        for (TurnView turn : view.unlockedTurns()) {
            if (turn.plannedReady() <= view.now() + view.horizon()
                    || view.currentAssignments().containsKey(turn.turnId())) {
                scope.add(turn);
            }
        }
        scope.sort(Comparator.comparingInt(TurnView::plannedReady).thenComparingInt(TurnView::turnId));
        return scope;
    }

    static List<TurnView> sortedByReady(List<TurnView> turns) {
        List<TurnView> sorted = new ArrayList<>(turns);
        sorted.sort(Comparator.comparingInt(TurnView::plannedReady).thenComparingInt(TurnView::turnId));
        return sorted;
    }

    static Map<Integer, CostModel.Use> initialReference(StrategyView view, CostModel model, List<TurnView> scope) {
        return model.referenceFromAssignments(scope, view.currentAssignments());
    }

    /** Greedy rule: compatible gate with wait <= 20 and lowest cost; REMOTE if none is feasible. */
    static Choice greedyChoice(TurnView turn, StrategyView view, CostModel model,
                               Map<String, Integer> freeAt, Map<Integer, CostModel.Use> reference,
                               boolean ignoreClosed) {
        String bestGate = null;
        double bestCost = Double.POSITIVE_INFINITY;
        for (String gate : model.usableCompatibleGates(turn, ignoreClosed)) {
            int free = freeAt.getOrDefault(gate, 0);
            int wait = Math.max(0, free - turn.plannedReady());
            if (wait > view.config().greedyRemoteThresholdMinutes()) {
                continue;
            }
            double cost = model.costFor(turn, gate, free, reference);
            if (cost < bestCost - 1e-12) {
                bestCost = cost;
                bestGate = gate;
            }
        }
        if (bestGate != null) {
            return new Choice(bestGate, bestCost);
        }
        return new Choice(Airport.REMOTE_ID, model.costFor(turn, Airport.REMOTE_ID, 0, reference));
    }

    /** Predict the use of a turn on a gate and update freeAt for contact gates. */
    static CostModel.Use predictUse(TurnView turn, String gate, Map<String, Integer> freeAt) {
        boolean remote = Airport.REMOTE_ID.equals(gate);
        int dock;
        int push;
        if (remote) {
            dock = turn.plannedReady();
            push = Math.max(turn.scheduledDep(), dock + turn.minTurnMinutes());
        } else {
            int free = freeAt.getOrDefault(gate, 0);
            dock = Math.max(turn.plannedReady(), free);
            push = Math.max(turn.scheduledDep(), dock + turn.minTurnMinutes());
            freeAt.put(gate, push + turn.clearanceMinutes());
        }
        return new CostModel.Use(gate, remote, dock, push);
    }

    static GreedyPlan greedyPlan(StrategyView view, CostModel model, List<TurnView> ordered,
                                 Map<String, Integer> startFree, Map<Integer, CostModel.Use> startReference,
                                 boolean ignoreClosed) {
        Map<String, Integer> free = new LinkedHashMap<>(startFree);
        Map<Integer, CostModel.Use> reference = new LinkedHashMap<>(startReference);
        Map<Integer, String> assignments = new LinkedHashMap<>();
        double total = 0.0;
        for (TurnView turn : ordered) {
            Choice choice = greedyChoice(turn, view, model, free, reference, ignoreClosed);
            assignments.put(turn.turnId(), choice.gate());
            total += choice.cost();
            reference.put(turn.turnId(), predictUse(turn, choice.gate(), free));
        }
        return new GreedyPlan(assignments, reference, free, total);
    }
}
