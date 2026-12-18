package com.gateexpectations.strategy;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.layout.Gate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * STATIC: plan all turns at minute 0 from scheduled times and no disruptions, then keep the plan.
 * Later calls only repair illegal assignments (incompatible, closed/announced-closed, cancelled).
 */
public final class StaticStrategy implements Strategy {
    public static final String ID = "static";
    private final Map<Integer, String> frozen = new LinkedHashMap<>();
    private boolean initialized = false;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Map<Integer, Assignment> plan(StrategyView view) {
        if (!initialized) {
            initialize(view);
            initialized = true;
        }
        CostModel model = new CostModel(view);
        List<TurnView> unlocked = new ArrayList<>(view.unlockedTurns());
        unlocked.sort(Comparator.comparingInt(TurnView::plannedReady).thenComparingInt(TurnView::turnId));
        Map<String, Integer> baseFree = model.baseFreeTimes();
        Map<Integer, String> chosen = new LinkedHashMap<>();
        List<TurnView> illegal = new ArrayList<>();
        for (TurnView turn : unlocked) {
            String current = frozen.get(turn.turnId());
            if (current != null && isLegal(current, turn, view)) {
                chosen.put(turn.turnId(), current);
            } else {
                illegal.add(turn);
            }
        }
        illegal.sort(Comparator.comparingInt(TurnView::plannedReady).thenComparingInt(TurnView::turnId));
        for (TurnView turn : illegal) {
            List<TurnView> others = new ArrayList<>();
            for (TurnView other : unlocked) {
                if (other.turnId() != turn.turnId()) {
                    others.add(other);
                }
            }
            CostModel.Forecast forecast = CostModel.forecast(others, chosen, baseFree);
            Map<Integer, CostModel.Use> reference = forecast.uses();
            Map<String, Integer> freeAt = forecast.freeAt();
            String bestGate = null;
            double bestCost = Double.POSITIVE_INFINITY;
            for (String gate : model.usableCompatibleGates(turn, false)) {
                double cost = model.costFor(turn, gate, freeAt.getOrDefault(gate, 0), reference);
                if (cost < bestCost - 1e-12) {
                    bestCost = cost;
                    bestGate = gate;
                }
            }
            if (bestGate == null) {
                bestGate = Airport.REMOTE_ID;
            }
            chosen.put(turn.turnId(), bestGate);
            frozen.put(turn.turnId(), bestGate);
        }
        Map<Integer, Assignment> result = new LinkedHashMap<>();
        for (TurnView turn : unlocked) {
            String gate = chosen.get(turn.turnId());
            if (gate != null) {
                result.put(turn.turnId(), new Assignment(gate));
            }
        }
        return result;
    }

    private void initialize(StrategyView view) {
        List<TurnView> initialTurns = new ArrayList<>();
        for (TurnView turn : view.unlockedTurns()) {
            initialTurns.add(new TurnView(turn.turnId(), turn.type(), turn.sizeClass(), turn.international(),
                    turn.scheduledArr(), turn.scheduledDep(), turn.scheduledArr(),
                    turn.arrivingPax(), turn.departingPax(), turn.homeHall(), false));
        }
        initialTurns.sort(Comparator.comparingInt(TurnView::plannedReady).thenComparingInt(TurnView::turnId));
        CostModel model = new CostModel(view);
        Map<String, Integer> baseFree = new LinkedHashMap<>();
        for (Gate gate : view.airport().gates()) {
            baseFree.put(gate.id(), 0);
        }
        PlanTools.GreedyPlan plan = PlanTools.greedyPlan(view, model, initialTurns, baseFree, Map.of(), true);
        frozen.putAll(plan.assignments());
    }

    private boolean isLegal(String gate, TurnView turn, StrategyView view) {
        if (Airport.REMOTE_ID.equals(gate)) {
            return true;
        }
        if (view.closedOrAnnouncedClosedGates().contains(gate)) {
            return false;
        }
        try {
            return view.airport().canUse(view.airport().gate(gate), turn.sizeClass(), turn.international());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
