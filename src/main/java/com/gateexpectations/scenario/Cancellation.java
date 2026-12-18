package com.gateexpectations.scenario;

/** An announced cancellation. The cancelled turn has no transfer links. */
public record Cancellation(int turnId, int announcedAt) {
}
