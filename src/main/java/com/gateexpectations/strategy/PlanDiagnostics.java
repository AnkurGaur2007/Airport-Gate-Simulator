package com.gateexpectations.strategy;

/** DP bookkeeping exposed to the simulator timings. */
public record PlanDiagnostics(int windowsExact, int windowsShrunk, long statesExplored) {
    public static final PlanDiagnostics ZERO = new PlanDiagnostics(0, 0, 0L);

    public PlanDiagnostics plus(PlanDiagnostics other) {
        return new PlanDiagnostics(
                windowsExact + other.windowsExact,
                windowsShrunk + other.windowsShrunk,
                statesExplored + other.statesExplored);
    }
}
