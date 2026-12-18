package com.gateexpectations.layout;

/** Piers and their fixed drawing directions and scales. */
public enum Pier {
    AN(Hall.HALL_A, 0.0, -1.0, 0.60),
    AS(Hall.HALL_A, 0.0, 1.0, 0.60),
    BE(Hall.HALL_B, 0.0, -1.0, 0.50),
    CS(Hall.HALL_C, 0.55, 0.835, 0.55);

    private final Hall hall;
    private final double drawDx;
    private final double drawDy;
    private final double drawScale;

    Pier(Hall hall, double drawDx, double drawDy, double drawScale) {
        this.hall = hall;
        this.drawDx = drawDx;
        this.drawDy = drawDy;
        this.drawScale = drawScale;
    }

    public Hall hall() {
        return hall;
    }

    public double drawDx() {
        return drawDx;
    }

    public double drawDy() {
        return drawDy;
    }

    public double drawScale() {
        return drawScale;
    }
}
