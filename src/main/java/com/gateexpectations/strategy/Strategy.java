package com.gateexpectations.strategy;

import java.util.Map;

/** Gate allocation strategy: returns assignments for unlocked turns it wants to set. */
public interface Strategy {
    Map<Integer, Assignment> plan(StrategyView view);

    String id();
}
