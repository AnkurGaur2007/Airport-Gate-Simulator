package com.gateexpectations.strategy;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.layout.Gate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Exact DP for one lookahead window under the CostModel and candidate set.
 * State = (turn index, predicted free times of the candidate gates). REMOTE has no state.
 */
public final class WindowSolver {
    public record Solution(double cost, Map<Integer, String> assignments, boolean budgetExceeded,
                           long states, int solvedWidth) {
    }

    private WindowSolver() {
    }

    public static Solution solve(List<TurnView> turns,
                                 List<List<String>> candidateGates,
                                 Map<String, Integer> baseFree,
                                 CostModel model,
                                 Map<Integer, CostModel.Use> reference,
                                 long stateBudget) {
        if (turns.size() != candidateGates.size()) {
            throw new IllegalArgumentException("turns and candidateGates must have the same size");
        }
        if (turns.isEmpty()) {
            return new Solution(0.0, Map.of(), false, 0L, 0);
        }
        Map<Integer, CostModel.Use> ref = reference == null ? Map.of() : reference;

        Set<String> unionSet = new LinkedHashSet<>();
        for (List<String> list : candidateGates) {
            unionSet.addAll(list);
        }
        List<String> union = new ArrayList<>();
        for (Gate gate : model.view().airport().gates()) {
            if (unionSet.contains(gate.id())) {
                union.add(gate.id());
            }
        }
        Map<String, Integer> unionIndex = new HashMap<>();
        int[] initialFree = new int[union.size()];
        for (int i = 0; i < union.size(); i++) {
            unionIndex.put(union.get(i), i);
            initialFree[i] = baseFree.getOrDefault(union.get(i), 0);
        }

        List<List<Option>> options = new ArrayList<>();
        for (int i = 0; i < turns.size(); i++) {
            TurnView turn = turns.get(i);
            List<Option> list = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (String gate : candidateGates.get(i)) {
                if (gate == null || !seen.add(gate)) {
                    continue;
                }
                Integer idx = unionIndex.get(gate);
                if (idx == null) {
                    throw new IllegalArgumentException("candidate gate not in airport: " + gate);
                }
                list.add(new Option(gate, idx, false, model.prepareOption(turn, gate, ref)));
            }
            list.add(new Option(Airport.REMOTE_ID, -1, true, model.prepareOption(turn, Airport.REMOTE_ID, ref)));
            options.add(list);
        }

        Search search = new Search(turns, options, model, ref, stateBudget);
        double cost;
        try {
            cost = search.solve(0, initialFree);
        } catch (BudgetExceeded e) {
            return new Solution(0.0, Map.of(), true, search.states, 0);
        }

        Map<Integer, String> assignments = new LinkedHashMap<>();
        int[] free = initialFree.clone();
        for (int i = 0; i < turns.size(); i++) {
            Option option = search.choice.get(new StateKey(i, free));
            if (option == null) {
                throw new IllegalStateException("DP choice missing at window step " + i);
            }
            assignments.put(turns.get(i).turnId(), option.gate);
            if (!option.remote) {
                TurnView turn = turns.get(i);
                int freeTime = free[option.unionIndex];
                int dock = Math.max(turn.plannedReady(), freeTime);
                int push = Math.max(turn.scheduledDep(), dock + turn.minTurnMinutes());
                free[option.unionIndex] = push + turn.clearanceMinutes();
            }
        }
        return new Solution(cost, assignments, false, search.states, turns.size());
    }

    private record Option(String gate, int unionIndex, boolean remote, CostModel.PreparedOption prepared) {
    }

    private static final class Search {
        final List<TurnView> turns;
        final List<List<Option>> options;
        final CostModel model;
        final Map<Integer, CostModel.Use> reference;
        final long budget;
        final Map<StateKey, Double> memo = new HashMap<>();
        final Map<StateKey, Option> choice = new HashMap<>();
        long states = 0L;

        Search(List<TurnView> turns, List<List<Option>> options, CostModel model,
               Map<Integer, CostModel.Use> reference, long budget) {
            this.turns = turns;
            this.options = options;
            this.model = model;
            this.reference = reference;
            this.budget = budget;
        }

        double solve(int step, int[] free) {
            if (step == turns.size()) {
                return 0.0;
            }
            StateKey key = new StateKey(step, free);
            Double cached = memo.get(key);
            if (cached != null) {
                return cached;
            }
            states++;
            if (states > budget) {
                throw new BudgetExceeded();
            }
            TurnView turn = turns.get(step);
            double best = Double.POSITIVE_INFINITY;
            Option bestOption = null;
            for (Option option : options.get(step)) {
                int freeTime = option.remote ? 0 : free[option.unionIndex];
                double cost = option.prepared.cost(freeTime);
                int[] next = free;
                if (!option.remote) {
                    next = free.clone();
                    int dock = Math.max(turn.plannedReady(), freeTime);
                    int push = Math.max(turn.scheduledDep(), dock + turn.minTurnMinutes());
                    next[option.unionIndex] = push + turn.clearanceMinutes();
                }
                double total = cost + solve(step + 1, next);
                if (total < best - 1e-12) {
                    best = total;
                    bestOption = option;
                }
            }
            memo.put(key, best);
            choice.put(key, bestOption);
            return best;
        }
    }

    private static final class StateKey {
        final int step;
        final int[] free;
        final int hash;

        StateKey(int step, int[] free) {
            this.step = step;
            this.free = free;
            this.hash = 31 * (31 + step) + Arrays.hashCode(this.free);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof StateKey key)) {
                return false;
            }
            return step == key.step && Arrays.equals(free, key.free);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private static final class BudgetExceeded extends RuntimeException {
        BudgetExceeded() {
            super(null, null, false, false);
        }
    }
}
