package com.gateexpectations.sim;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.layout.Gate;
import com.gateexpectations.scenario.GateOutage;
import com.gateexpectations.scenario.Scenario;
import com.gateexpectations.scenario.ScenarioTruth;
import com.gateexpectations.scenario.Turn;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Independent feasibility checks on a RunResult against the scenario, truth and airport. */
public final class RunValidator {
    public record ValidationResult(boolean passed, String reason) {
    }

    private RunValidator() {
    }

    public static ValidationResult validate(Scenario scenario, ScenarioTruth truth, Airport airport, RunResult result) {
        Objects.requireNonNull(scenario, "scenario");
        Objects.requireNonNull(truth, "truth");
        Objects.requireNonNull(airport, "airport");
        Objects.requireNonNull(result, "result");

        Map<Integer, Turn> scenarioTurns = new LinkedHashMap<>();
        for (Turn turn : scenario.turns()) {
            scenarioTurns.put(turn.id(), turn);
        }
        Map<Integer, RunResult.TurnResult> resultTurns = new LinkedHashMap<>();
        for (RunResult.TurnResult turn : result.turns()) {
            if (resultTurns.put(turn.turnId(), turn) != null) {
                return fail("duplicate turn in result: " + turn.turnId());
            }
        }
        if (resultTurns.size() != scenarioTurns.size()) {
            return fail("result turn count " + resultTurns.size() + " != scenario " + scenarioTurns.size());
        }
        for (int id : scenarioTurns.keySet()) {
            if (!resultTurns.containsKey(id)) {
                return fail("missing turn in result: " + id);
            }
        }

        Map<Integer, String> finalAssignment = new HashMap<>();
        for (RunResult.ReplanEntry entry : result.replans()) {
            for (RunResult.AssignmentChange change : entry.changes()) {
                if (!scenarioTurns.containsKey(change.turnId())) {
                    return fail("replan change for unknown turn " + change.turnId());
                }
                finalAssignment.put(change.turnId(), change.to());
            }
        }

        Map<String, List<RunResult.TurnResult>> byGate = new LinkedHashMap<>();
        for (Turn turn : scenario.turns()) {
            RunResult.TurnResult tr = resultTurns.get(turn.id());
            int trueReady = truth.readyForGate(turn);
            int trueTurn = truth.trueTurn(turn);
            if (tr.trueReadyAt() != trueReady) {
                return fail("turn " + turn.id() + " trueReadyAt " + tr.trueReadyAt() + " != " + trueReady);
            }
            if (tr.trueTurnMinutes() != trueTurn) {
                return fail("turn " + turn.id() + " trueTurnMinutes " + tr.trueTurnMinutes() + " != " + trueTurn);
            }
            if (tr.clearanceMinutes() != turn.type().clearanceMinutes()) {
                return fail("turn " + turn.id() + " clearanceMinutes mismatch");
            }
            if (RunResult.CANCELLED.equals(tr.status())) {
                if (tr.gate() != null || tr.remote() || tr.forcedRemote()
                        || tr.dockAt() >= 0 || tr.pushAt() >= 0 || tr.waitMin() != 0) {
                    return fail("cancelled turn " + turn.id() + " has operational fields");
                }
                if (finalAssignment.get(turn.id()) != null) {
                    return fail("cancelled turn " + turn.id() + " still has a final assignment");
                }
                continue;
            }
            if (!RunResult.COMPLETED.equals(tr.status())) {
                return fail("turn " + turn.id() + " has status " + tr.status());
            }
            if (tr.gate() == null) {
                return fail("completed turn " + turn.id() + " has no gate");
            }
            if (tr.dockAt() < trueReady) {
                return fail("turn " + turn.id() + " docked before ready");
            }
            if (tr.pushAt() < tr.dockAt() + trueTurn) {
                return fail("turn " + turn.id() + " pushed back before dock + trueTurn");
            }
            if (tr.waitMin() < 0) {
                return fail("turn " + turn.id() + " has negative wait");
            }
            boolean isRemote = Airport.REMOTE_ID.equals(tr.gate());
            if (isRemote != tr.remote()) {
                return fail("turn " + turn.id() + " remote flag does not match gate");
            }
            if (isRemote) {
                if (tr.waitMin() != 0) {
                    return fail("remote turn " + turn.id() + " has wait " + tr.waitMin());
                }
            } else {
                if (tr.waitMin() != tr.dockAt() - trueReady) {
                    return fail("turn " + turn.id() + " waitMin " + tr.waitMin()
                            + " != dock-ready " + (tr.dockAt() - trueReady));
                }
                Gate gate;
                try {
                    gate = airport.gate(tr.gate());
                } catch (IllegalArgumentException e) {
                    return fail("turn " + turn.id() + " uses unknown gate " + tr.gate());
                }
                if (!airport.canUse(gate, turn.sizeClass(), turn.international())) {
                    return fail("turn " + turn.id() + " gate " + tr.gate() + " is incompatible");
                }
                for (GateOutage outage : scenario.gateOutages()) {
                    if (outage.gateId().equals(tr.gate())
                            && tr.dockAt() >= outage.start() && tr.dockAt() < outage.end()) {
                        return fail("turn " + turn.id() + " docked at closed gate " + tr.gate());
                    }
                }
                byGate.computeIfAbsent(tr.gate(), k -> new ArrayList<>()).add(tr);
            }
            if (!(tr.forcedRemote() && isRemote)) {
                if (!Objects.equals(finalAssignment.get(turn.id()), tr.gate())) {
                    return fail("turn " + turn.id() + " final replan assignment "
                            + finalAssignment.get(turn.id()) + " != used gate " + tr.gate());
                }
            }
        }

        for (Map.Entry<String, List<RunResult.TurnResult>> entry : byGate.entrySet()) {
            List<RunResult.TurnResult> list = entry.getValue();
            list.sort(Comparator.comparingInt(RunResult.TurnResult::dockAt)
                    .thenComparingInt(RunResult.TurnResult::turnId));
            for (int i = 1; i < list.size(); i++) {
                RunResult.TurnResult prev = list.get(i - 1);
                RunResult.TurnResult cur = list.get(i);
                if (cur.dockAt() < prev.pushAt() + prev.clearanceMinutes()) {
                    return fail("gate " + entry.getKey() + " clearance/overlap between turns "
                            + prev.turnId() + " and " + cur.turnId());
                }
            }
        }
        return new ValidationResult(true, "");
    }

    private static ValidationResult fail(String reason) {
        return new ValidationResult(false, reason);
    }
}
