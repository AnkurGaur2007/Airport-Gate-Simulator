package com.gateexpectations.scenario;

import java.util.Objects;

/** Public scenario plus its hidden truth, generated together from one random stream. */
public record GeneratedScenario(Scenario scenario, ScenarioTruth truth) {
    public GeneratedScenario {
        Objects.requireNonNull(scenario, "scenario");
        Objects.requireNonNull(truth, "truth");
    }
}
