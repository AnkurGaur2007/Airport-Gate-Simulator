package com.gateexpectations.strategy;

/** A known transfer link between two turns. */
public record LinkView(int fromTurn, int toTurn, int pax) {
}
