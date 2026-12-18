package com.gateexpectations.scenario;

/** A public ETA update: ready-for-gate estimate announced at {@code knownAt}. */
public record EtaUpdate(int turnId, int sequence, int knownAt, int eta) {
    public EtaUpdate {
        if (sequence < 1) {
            throw new IllegalArgumentException("ETA sequence must be >= 1");
        }
    }
}
