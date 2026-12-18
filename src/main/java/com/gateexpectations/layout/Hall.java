package com.gateexpectations.layout;

/** Terminal halls and their fixed map-space anchor points (0..1000 by 0..600). */
public enum Hall {
    HALL_A("Domestic terminal", 160.0, 350.0),
    HALL_B("International terminal", 480.0, 350.0),
    HALL_C("Satellite (train)", 830.0, 350.0);

    private final String label;
    private final double drawX;
    private final double drawY;

    Hall(String label, double drawX, double drawY) {
        this.label = label;
        this.drawX = drawX;
        this.drawY = drawY;
    }

    public String label() {
        return label;
    }

    public double drawX() {
        return drawX;
    }

    public double drawY() {
        return drawY;
    }
}
