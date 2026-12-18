package com.gateexpectations.strategy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * DP: exact inside a lookahead window of W turns under the CostModel and K-gate candidate set.
 * A deterministic state budget shrinks W by 1 on overflow. Greedy handles the horizon tail.
 */
public final class DpStrategy implements Strategy, DiagnosticStrategy {
    public static final String ID = "dp";
    public static final int DEFAULT_WINDOW = 6;
    public static final int DEFAULT_CANDIDATES = 5;
    public static final long DEFAULT_STATE_BUDGET = 400_000L;

    private final int windowSize;
    private final int candidateLimit;
    private final long stateBudget;
    private int windowsExact = 0;
    private int windowsShrunk = 0;
    private long statesExplored = 0L;

    public DpStrategy() {
        this(DEFAULT_WINDOW, DEFAULT_CANDIDATES, DEFAULT_STATE_BUDGET);
    }

    public DpStrategy(int windowSize, int candidateLimit, long stateBudget) {
        if (windowSize < 0 || candidateLimit < 0 || stateBudget < 0) {
            throw new IllegalArgumentException("DP settings must be >= 0");
        }
        this.windowSize = windowSize;
        this.candidateLimit = candidateLimit;
        this.stateBudget = stateBudget;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public PlanDiagnostics diagnostics() {
        return new PlanDiagnostics(windowsExact, windowsShrunk, statesExplored);
    }

    @Override
    public Map<Integer, Assignment> plan(StrategyView view) {
        CostModel model = new CostModel(view);
        List<TurnView> scope = PlanTools.scopeTurns(view);
        if (scope.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> baseFree = model.baseFreeTimes();
        Map<Integer, CostModel.Use> initialReference = PlanTools.initialReference(view, model, scope);
        PlanTools.GreedyPlan greedy = PlanTools.greedyPlan(view, model, scope, baseFree, initialReference, false);
        int requested = Math.min(windowSize, scope.size());
        if (requested <= 0) {
            return toAssignments(greedy.assignments());
        }

        PassResult first = solvePass(view, model, scope, requested, baseFree, greedy.uses(), greedy.assignments());
        PassResult best = first;
        if (!first.fallback()) {
            PassResult second = solvePass(view, model, scope, requested, baseFree, first.reference(), first.assignments());
            if (!second.fallback() && second.windowCost() < first.windowCost() - 1e-9) {
                best = second;
            }
        }
        return toAssignments(best.assignments());
    }

    private PassResult solvePass(StrategyView view, CostModel model, List<TurnView> scope, int requested,
                                 Map<String, Integer> baseFree, Map<Integer, CostModel.Use> tentativeReference,
                                 Map<Integer, String> fallbackAssignments) {
        for (int width = requested; width >= 1; width--) {
            List<TurnView> window = scope.subList(0, width);
            List<List<String>> candidates = new ArrayList<>();
            for (TurnView turn : window) {
                candidates.add(model.cheapestCompatibleGates(turn, candidateLimit, tentativeReference));
            }
            WindowSolver.Solution solution = WindowSolver.solve(
                    window, candidates, baseFree, model, tentativeReference, stateBudget);
            statesExplored += solution.states();
            if (solution.budgetExceeded()) {
                continue;
            }
            if (width == requested) {
                windowsExact++;
            } else {
                windowsShrunk++;
            }

            Map<Integer, String> assignments = new LinkedHashMap<>();
            for (TurnView turn : window) {
                assignments.put(turn.turnId(), solution.assignments().get(turn.turnId()));
            }
            CostModel.Forecast windowForecast = CostModel.forecast(window, solution.assignments(), baseFree);
            Map<Integer, CostModel.Use> reference = new LinkedHashMap<>(tentativeReference);
            reference.putAll(windowForecast.uses());
            Map<String, Integer> free = new LinkedHashMap<>(windowForecast.freeAt());
            for (int i = width; i < scope.size(); i++) {
                TurnView turn = scope.get(i);
                PlanTools.Choice choice = PlanTools.greedyChoice(turn, view, model, free, reference, false);
                assignments.put(turn.turnId(), choice.gate());
                reference.put(turn.turnId(), PlanTools.predictUse(turn, choice.gate(), free));
            }
            return new PassResult(assignments, reference, solution.cost(), false);
        }
        windowsShrunk++;
        return new PassResult(new LinkedHashMap<>(fallbackAssignments), tentativeReference,
                Double.POSITIVE_INFINITY, true);
    }

    private static Map<Integer, Assignment> toAssignments(Map<Integer, String> gates) {
        Map<Integer, Assignment> result = new LinkedHashMap<>();
        for (Map.Entry<Integer, String> entry : gates.entrySet()) {
            result.put(entry.getKey(), new Assignment(entry.getValue()));
        }
        return result;
    }

    private record PassResult(Map<Integer, String> assignments, Map<Integer, CostModel.Use> reference,
                              double windowCost, boolean fallback) {
    }
}
