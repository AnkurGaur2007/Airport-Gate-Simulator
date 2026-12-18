package com.gateexpectations.scenario;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The five pinned presets. Any preset id can also be generated with a custom seed. */
public final class Presets {
    public static final String CALM_TUESDAY = "calm-tuesday";
    public static final String THUNDERSTORM_THURSDAY = "thunderstorm-thursday";
    public static final String HOLIDAY_FRIDAY = "holiday-friday";
    public static final String FOGGY_MORNING = "foggy-morning";
    public static final String GATE_OUTAGE_CHAOS = "gate-outage-chaos";

    private static final Map<String, Preset> ALL = new LinkedHashMap<>();

    static {
        add(new Preset(CALM_TUESDAY, "Calm Tuesday", 101, 48,
                0.12, 0.02, false, 15, 45, null, 0, 1, 0, false));
        add(new Preset(THUNDERSTORM_THURSDAY, "Thunderstorm Thursday", 202, 56,
                0.22, 0.08, false, 15, 45,
                new WeatherSpec(WeatherKind.STORM, 540, 690, 25, 90, 0.75), 1, 2, 1, false));
        add(new Preset(HOLIDAY_FRIDAY, "Holiday Friday", 303, 64,
                0.22, 0.08, true, 8, 25, null, 1, 2, 0, false));
        add(new Preset(FOGGY_MORNING, "Foggy Morning", 404, 50,
                0.22, 0.08, false, 15, 45,
                new WeatherSpec(WeatherKind.FOG, 30, 270, 15, 60, 0.70), 1, 1, 1, false));
        add(new Preset(GATE_OUTAGE_CHAOS, "Gate Outage Chaos", 505, 54,
                0.22, 0.08, false, 15, 45, null, 3, 4, 3, true));
    }

    private Presets() {
    }

    private static void add(Preset preset) {
        ALL.put(preset.id(), preset);
    }

    public static List<Preset> all() {
        return List.copyOf(ALL.values());
    }

    public static List<String> ids() {
        return List.copyOf(ALL.keySet());
    }

    public static Preset require(String id) {
        Preset preset = id == null ? null : ALL.get(id);
        if (preset == null) {
            throw new IllegalArgumentException("unknown preset: " + id + " (expected one of " + String.join(", ", ALL.keySet()) + ")");
        }
        return preset;
    }
}
