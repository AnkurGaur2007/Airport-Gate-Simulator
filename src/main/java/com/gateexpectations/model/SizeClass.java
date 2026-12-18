package com.gateexpectations.model;

/** Aircraft and gate size classes. A larger gate accepts every class ranked below it. */
public enum SizeClass {
    REGIONAL(0),
    NARROW(1),
    WIDE(2);

    private final int rank;

    SizeClass(int rank) {
        this.rank = rank;
    }

    /** True when an aircraft of this class fits a gate of {@code gateClass}. */
    public boolean fitsIn(SizeClass gateClass) {
        return this.rank <= gateClass.rank;
    }
}
