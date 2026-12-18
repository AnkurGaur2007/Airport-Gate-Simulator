package com.gateexpectations.strategy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** GREEDY: grab the closest suitable gate now, with REMOTE when wait would exceed 20 minutes. */
public final class GreedyStrategy implements Strategy {
    public static final String ID = "greedy";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Map<Integer, Assignment> plan(StrategyView view) {
        CostModel model = new CostModel(view);
        List<TurnView> scope = PlanTools.scopeTurns(view);
        Map<String, Integer> baseFree = model.baseFreeTimes();
        Map<Integer, CostModel.Use> reference = PlanTools.initialReference(view, model, scope);
        PlanTools.GreedyPlan plan = PlanTools.greedyPlan(view, model, scope, baseFree, reference, false);
        Map<Integer, Assignment> result = new LinkedHashMap<>();
        for (Map.Entry<Integer, String> entry : plan.assignments().entrySet()) {
            result.put(entry.getKey(), new Assignment(entry.getValue()));
        }
        return result;
    }
}
