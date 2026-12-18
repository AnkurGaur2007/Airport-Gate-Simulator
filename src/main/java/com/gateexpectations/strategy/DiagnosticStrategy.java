package com.gateexpectations.strategy;

/** Optional strategy diagnostics; the simulator reads these into RunResult timings. */
public interface DiagnosticStrategy {
    PlanDiagnostics diagnostics();
}
