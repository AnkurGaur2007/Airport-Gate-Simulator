package com.gateexpectations.layout;

import com.gateexpectations.model.SizeClass;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Airport geometry and distance rules. Distances are whole meters; walking speed is 75 m/min.
 * Standard links: A-B 450, A-C 700, B-C 700; pier link AN-AS 120. Piers: AN 150, AS 180, BE 200, CS 120.
 */
public final class Airport {
    public static final String REMOTE_ID = "REMOTE";
    public static final int REMOTE_WALK_METERS = 150;
    public static final int REMOTE_BUS_MINUTES = 12;
    public static final double WALK_METERS_PER_MINUTE = 75.0;

    private static final double MAP_WIDTH = 1000.0;
    private static final double MAP_HEIGHT = 600.0;

    private static final Map<Pier, Integer> STANDARD_ROOTS = Map.of(
            Pier.AN, 150, Pier.AS, 180, Pier.BE, 200, Pier.CS, 120);
    private static final Map<String, Integer> STANDARD_PIER_LINKS = Map.of("AN-AS", 120);
    private static final Map<String, Integer> STANDARD_HALL_LINKS = Map.of(
            "HALL_A-HALL_B", 450, "HALL_A-HALL_C", 700, "HALL_B-HALL_C", 700);

    private static final Airport STANDARD = buildStandard();

    private final List<Gate> gates;
    private final Map<String, Gate> gatesById;
    private final Map<Pier, Integer> pierRoots;
    private final Map<String, Integer> pierLinks;
    private final Map<String, Integer> hallLinks;
    private final Map<String, double[]> coordinates;

    private Airport(List<Gate> gates,
                    Map<Pier, Integer> pierRoots,
                    Map<String, Integer> pierLinks,
                    Map<String, Integer> hallLinks) {
        this.gates = List.copyOf(gates);
        this.gatesById = new LinkedHashMap<>();
        this.pierRoots = Collections.unmodifiableMap(new LinkedHashMap<>(pierRoots));
        this.pierLinks = Collections.unmodifiableMap(new LinkedHashMap<>(pierLinks));
        this.hallLinks = Collections.unmodifiableMap(new LinkedHashMap<>(hallLinks));
        this.coordinates = new LinkedHashMap<>();

        for (Gate gate : this.gates) {
            if (gatesById.put(gate.id(), gate) != null) {
                throw new IllegalArgumentException("duplicate gate id: " + gate.id());
            }
            Integer root = this.pierRoots.get(gate.pier());
            if (root == null) {
                throw new IllegalArgumentException("missing pier root for " + gate.pier());
            }
            double visual = gate.pier().drawScale() * (root + gate.pos());
            double x = gate.hall().drawX() + gate.pier().drawDx() * visual;
            double y = gate.hall().drawY() + gate.pier().drawDy() * visual;
            if (x < 0.0 || x > MAP_WIDTH || y < 0.0 || y > MAP_HEIGHT) {
                throw new IllegalArgumentException("drawing coordinates out of map bounds for gate " + gate.id());
            }
            coordinates.put(gate.id(), new double[]{x, y});
        }
        if (this.gates.isEmpty()) {
            throw new IllegalArgumentException("airport needs at least one gate");
        }
    }

    private static Airport buildStandard() {
        List<Gate> list = new ArrayList<>();
        int[] anPos = {60, 105, 150, 195};
        for (int i = 0; i < 4; i++) {
            list.add(new Gate("A" + (i + 1), Pier.AN, anPos[i], SizeClass.NARROW, false));
        }
        for (int i = 0; i < 4; i++) {
            SizeClass size = i < 2 ? SizeClass.NARROW : SizeClass.REGIONAL;
            list.add(new Gate("A" + (i + 5), Pier.AS, anPos[i], size, false));
        }
        int[] bePos = {50, 105, 160, 215, 270, 325};
        for (int i = 0; i < 6; i++) {
            SizeClass size = i < 2 ? SizeClass.WIDE : SizeClass.NARROW;
            list.add(new Gate("B" + (i + 1), Pier.BE, bePos[i], size, true));
        }
        int[] csPos = {40, 100, 160, 220};
        for (int i = 0; i < 4; i++) {
            SizeClass size = i < 2 ? SizeClass.WIDE : SizeClass.NARROW;
            list.add(new Gate("C" + (i + 1), Pier.CS, csPos[i], size, true));
        }
        return of(list, STANDARD_ROOTS, STANDARD_PIER_LINKS, STANDARD_HALL_LINKS);
    }

    public static Airport standard() {
        return STANDARD;
    }

    /** Custom airport from gates plus links; used by hand cases. */
    public static Airport of(List<Gate> gates,
                             Map<Pier, Integer> pierRoots,
                             Map<String, Integer> pierLinks,
                             Map<String, Integer> hallLinks) {
        Objects.requireNonNull(gates, "gates");
        Objects.requireNonNull(pierRoots, "pierRoots");
        Objects.requireNonNull(pierLinks, "pierLinks");
        Objects.requireNonNull(hallLinks, "hallLinks");
        if (gates.isEmpty()) {
            throw new IllegalArgumentException("airport needs at least one gate");
        }

        Map<Pier, Integer> roots = new LinkedHashMap<>();
        for (Map.Entry<Pier, Integer> e : pierRoots.entrySet()) {
            if (e.getKey() == null || e.getValue() == null || e.getValue() < 0) {
                throw new IllegalArgumentException("invalid pier root: " + e);
            }
            roots.put(e.getKey(), e.getValue());
        }

        Map<String, Integer> pLinks = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : pierLinks.entrySet()) {
            String[] parts = e.getKey() == null ? new String[0] : e.getKey().split("-");
            if (parts.length != 2 || e.getValue() == null || e.getValue() < 0) {
                throw new IllegalArgumentException("bad pier link: " + e);
            }
            Pier a;
            Pier b;
            try {
                a = Pier.valueOf(parts[0]);
                b = Pier.valueOf(parts[1]);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("bad pier link: " + e.getKey());
            }
            if (a == b || a.hall() != b.hall()) {
                throw new IllegalArgumentException("pier link must join two piers in one hall: " + e.getKey());
            }
            pLinks.put(pierKey(a, b), e.getValue());
        }

        Map<String, Integer> hLinks = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : hallLinks.entrySet()) {
            String[] parts = e.getKey() == null ? new String[0] : e.getKey().split("-");
            if (parts.length != 2 || e.getValue() == null || e.getValue() < 0) {
                throw new IllegalArgumentException("bad hall link: " + e);
            }
            Hall a;
            Hall b;
            try {
                a = Hall.valueOf(parts[0]);
                b = Hall.valueOf(parts[1]);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("bad hall link: " + e.getKey());
            }
            if (a == b) {
                throw new IllegalArgumentException("hall link must join two different halls: " + e.getKey());
            }
            hLinks.put(hallKey(a, b), e.getValue());
        }
        return new Airport(gates, roots, pLinks, hLinks);
    }

    /** Custom airport from a gate list, using the standard roots and links where both ends exist. */
    public static Airport custom(List<Gate> gates) {
        Objects.requireNonNull(gates, "gates");
        java.util.Set<Pier> usedPiers = new java.util.HashSet<>();
        java.util.Set<Hall> usedHalls = new java.util.HashSet<>();
        for (Gate gate : gates) {
            usedPiers.add(gate.pier());
            usedHalls.add(gate.hall());
        }
        Map<Pier, Integer> roots = new LinkedHashMap<>();
        for (Pier pier : Pier.values()) {
            if (usedPiers.contains(pier)) {
                roots.put(pier, STANDARD_ROOTS.get(pier));
            }
        }
        Map<String, Integer> pLinks = new LinkedHashMap<>();
        for (Pier a : Pier.values()) {
            for (Pier b : Pier.values()) {
                if (a.ordinal() < b.ordinal() && usedPiers.contains(a) && usedPiers.contains(b)) {
                    Integer link = STANDARD_PIER_LINKS.get(pierKey(a, b));
                    if (link != null) {
                        pLinks.put(pierKey(a, b), link);
                    }
                }
            }
        }
        Map<String, Integer> hLinks = new LinkedHashMap<>();
        for (Hall a : Hall.values()) {
            for (Hall b : Hall.values()) {
                if (a.ordinal() < b.ordinal() && usedHalls.contains(a) && usedHalls.contains(b)) {
                    Integer link = STANDARD_HALL_LINKS.get(hallKey(a, b));
                    if (link != null) {
                        hLinks.put(hallKey(a, b), link);
                    }
                }
            }
        }
        return of(gates, roots, pLinks, hLinks);
    }

    public List<Gate> gates() {
        return gates;
    }

    public Gate gate(String id) {
        Objects.requireNonNull(id, "gate id");
        Gate gate = gatesById.get(id);
        if (gate == null) {
            throw new IllegalArgumentException("unknown gate: " + id);
        }
        return gate;
    }

    public double x(Gate gate) {
        return coordinatesFor(gate)[0];
    }

    public double y(Gate gate) {
        return coordinatesFor(gate)[1];
    }

    private double[] coordinatesFor(Gate gate) {
        Objects.requireNonNull(gate, "gate");
        double[] xy = coordinates.get(gate.id());
        if (xy == null) {
            throw new IllegalArgumentException("unknown gate: " + gate.id());
        }
        return xy;
    }

    public int gateToHall(Gate gate) {
        Objects.requireNonNull(gate, "gate");
        return pierRoot(gate.pier()) + gate.pos();
    }

    public int gateToHome(Gate gate, Hall home) {
        Objects.requireNonNull(gate, "gate");
        Objects.requireNonNull(home, "home");
        int meters = gateToHall(gate);
        if (gate.hall() != home) {
            meters += hallLink(gate.hall(), home);
        }
        return meters;
    }

    public int gateToGate(Gate g1, Gate g2) {
        Objects.requireNonNull(g1, "g1");
        Objects.requireNonNull(g2, "g2");
        if (g1.pier() == g2.pier()) {
            return Math.abs(g1.pos() - g2.pos());
        }
        if (g1.hall() == g2.hall()) {
            Integer link = pierLinks.get(pierKey(g1.pier(), g2.pier()));
            if (link == null) {
                throw new IllegalArgumentException("no pier link between " + g1.pier() + " and " + g2.pier());
            }
            return g1.pos() + link + g2.pos();
        }
        return gateToHall(g1) + hallLink(g1.hall(), g2.hall()) + gateToHall(g2);
    }

    public int hallLink(Hall a, Hall b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a == b) {
            return 0;
        }
        Integer link = hallLinks.get(hallKey(a, b));
        if (link == null) {
            throw new IllegalArgumentException("no hall link between " + a + " and " + b);
        }
        return link;
    }

    private int pierRoot(Pier pier) {
        Integer root = pierRoots.get(pier);
        if (root == null) {
            throw new IllegalArgumentException("missing pier root for " + pier);
        }
        return root;
    }

    public static double walkMinutes(double meters) {
        return meters / WALK_METERS_PER_MINUTE;
    }

    public double remoteWalkMinutes() {
        return walkMinutes(REMOTE_WALK_METERS);
    }

    public double remoteTotalMinutes() {
        return remoteWalkMinutes() + REMOTE_BUS_MINUTES;
    }

    public boolean sizeCompatible(Gate gate, SizeClass aircraftSize) {
        Objects.requireNonNull(gate, "gate");
        Objects.requireNonNull(aircraftSize, "aircraftSize");
        return aircraftSize.fitsIn(gate.sizeClass());
    }

    public boolean canUse(Gate gate, SizeClass aircraftSize, boolean international) {
        return sizeCompatible(gate, aircraftSize) && (!international || gate.internationalCapable());
    }

    public List<Gate> compatibleGates(SizeClass aircraftSize, boolean international) {
        Objects.requireNonNull(aircraftSize, "aircraftSize");
        List<Gate> result = new ArrayList<>();
        for (Gate gate : gates) {
            if (canUse(gate, aircraftSize, international)) {
                result.add(gate);
            }
        }
        return List.copyOf(result);
    }

    private static String pierKey(Pier a, Pier b) {
        return a.ordinal() <= b.ordinal() ? a.name() + "-" + b.name() : b.name() + "-" + a.name();
    }

    private static String hallKey(Hall a, Hall b) {
        return a.ordinal() <= b.ordinal() ? a.name() + "-" + b.name() : b.name() + "-" + a.name();
    }
}
