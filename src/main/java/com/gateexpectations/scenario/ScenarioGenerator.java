package com.gateexpectations.scenario;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.layout.Gate;
import com.gateexpectations.layout.Hall;
import com.gateexpectations.model.AircraftType;
import com.gateexpectations.model.Airline;
import com.gateexpectations.model.CityPools;
import com.gateexpectations.model.SizeClass;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** Deterministic realistic scenario generator. Randomness is pinned for a stable canonical dump. */
public final class ScenarioGenerator {
    public static final int MIN_SEED = 0;
    public static final int MAX_SEED = 999_999;
    private static final List<AircraftType> NARROW_TYPES = List.of(
            AircraftType.A320, AircraftType.B737_800, AircraftType.A321);
    private static final List<AircraftType> WIDE_TYPES = List.of(
            AircraftType.B787_9, AircraftType.A350_900, AircraftType.B777_300ER);

    private ScenarioGenerator() {
    }

    public static GeneratedScenario generate(String presetId, int seed) {
        Preset preset = Presets.require(presetId);
        if (seed < MIN_SEED || seed > MAX_SEED) {
            throw new IllegalArgumentException("seed must be in 0..999999");
        }
        Random rng = new Random((long) seed * 1_000_003L + preset.id().hashCode());

        List<WorkTurn> turns = buildSchedule(preset, rng);
        drawPassengers(preset, rng, turns);
        List<DraftLink> draftLinks = buildTransfers(rng, turns);
        TruthBuild truthBuild = buildTruth(preset, rng, turns);
        List<EtaUpdate> etaUpdates = buildEtaUpdates(rng, turns, truthBuild.byTurn());

        List<WeatherWindow> windows = new ArrayList<>();
        if (truthBuild.window() != null) {
            windows.add(truthBuild.window());
        }

        List<GateOutage> outages = buildOutages(preset, rng);
        List<AircraftSwap> swaps = buildSwaps(preset, rng, turns);
        Set<Integer> swappedIds = new HashSet<>();
        for (AircraftSwap swap : swaps) {
            swappedIds.add(swap.turnId());
        }
        List<Cancellation> cancellations = buildCancellations(preset, rng, turns, swappedIds);
        Set<Integer> cancelledIds = new HashSet<>();
        for (Cancellation cancellation : cancellations) {
            cancelledIds.add(cancellation.turnId());
        }
        List<Link> links = trimLinks(draftLinks, turns, cancelledIds);

        List<Turn> finalTurns = new ArrayList<>();
        for (WorkTurn turn : turns) {
            finalTurns.add(turn.toTurn());
        }
        Scenario scenario = new Scenario(
                preset.id(), preset.displayName(), seed, finalTurns, links, etaUpdates,
                windows, outages, swaps, cancellations);
        return new GeneratedScenario(scenario, new ScenarioTruth(truthBuild.byTurn()));
    }

    // Step 1: schedule.
    private static List<WorkTurn> buildSchedule(Preset preset, Random rng) {
        List<WorkTurn> turns = new ArrayList<>();
        for (int id = 0; id < preset.turns(); id++) {
            double bucket = rng.nextDouble();
            double center;
            if (bucket < 0.30) {
                center = 150.0;
            } else if (bucket < 0.60) {
                center = 420.0;
            } else if (bucket < 0.85) {
                center = 780.0;
            } else {
                center = 30.0 + rng.nextDouble() * 1020.0;
            }
            double rawArrival = center + rng.nextGaussian() * 35.0;
            int scheduledArr = clamp(roundTo5(clamp(rawArrival, 30.0, 1050.0)), 30, 1050);
            Airline airline = pickAirline(rng);
            List<AircraftType> fleet = airline.fleet();
            AircraftType type = fleet.get(rng.nextInt(fleet.size()));
            int slack = uniformInt(rng, preset.slackMin(), preset.slackMax());
            int scheduledDep = scheduledArr + roundTo5(type.minTurnMinutes() + slack);
            boolean international = rng.nextDouble() < airline.internationalShare();
            List<String> cities = international ? CityPools.INTERNATIONAL : CityPools.DOMESTIC;
            String origin = cities.get(rng.nextInt(cities.size()));
            String destination = cities.get(rng.nextInt(cities.size()));
            int flightNumber = 100 + rng.nextInt(800);
            String inboundNo = airline.code() + " " + flightNumber;
            String outboundNo = airline.code() + " " + (flightNumber + 1);
            Hall homeHall = international ? Hall.HALL_B : Hall.HALL_A;
            turns.add(new WorkTurn(id, airline, type, international, inboundNo, outboundNo,
                    origin, destination, scheduledArr, scheduledDep, homeHall));
        }
        return turns;
    }

    private static Airline pickAirline(Random rng) {
        double r = rng.nextDouble();
        if (r < 0.25) {
            return Airline.KIWI_AIR;
        }
        if (r < 0.40) {
            return Airline.SKYHOP;
        }
        if (r < 0.75) {
            return Airline.NIMBUS;
        }
        return Airline.ORBIT_GLOBAL;
    }

    // Step 2: passengers.
    private static void drawPassengers(Preset preset, Random rng, List<WorkTurn> turns) {
        double mean = preset.highLoadFactors() ? 0.94 : 0.82;
        double sd = preset.highLoadFactors() ? 0.04 : 0.08;
        for (WorkTurn turn : turns) {
            turn.arrivingPax = drawPax(rng, turn.type.seats(), mean, sd);
            turn.departingPax = drawPax(rng, turn.type.seats(), mean, sd);
        }
    }

    private static int drawPax(Random rng, int seats, double mean, double sd) {
        double load = clamp(mean + sd * rng.nextGaussian(), 0.55, 1.0);
        return clamp((int) Math.round(seats * load), 0, seats);
    }

    // Step 3: transfers.
    private static List<DraftLink> buildTransfers(Random rng, List<WorkTurn> turns) {
        int n = turns.size();
        int[] inboundTotal = new int[n];
        List<DraftLink> links = new ArrayList<>();
        for (WorkTurn from : turns) {
            List<Integer> candidates = new ArrayList<>();
            List<Integer> sameKind = new ArrayList<>();
            for (WorkTurn to : turns) {
                if (to.id == from.id) {
                    continue;
                }
                int gap = to.scheduledDep - from.scheduledArr;
                if (gap < 75 || gap > 300) {
                    continue;
                }
                candidates.add(to.id);
                if (to.international == from.international) {
                    sameKind.add(to.id);
                }
            }
            List<Integer> pool = sameKind.isEmpty() ? candidates : sameKind;
            if (pool.isEmpty()) {
                continue;
            }
            int k = Math.min(pool.size(), 1 + rng.nextInt(3));
            List<Integer> shuffled = new ArrayList<>(pool);
            for (int i = 0; i < k; i++) {
                int j = i + rng.nextInt(shuffled.size() - i);
                Collections.swap(shuffled, i, j);
            }
            List<Integer> chosen = new ArrayList<>(shuffled.subList(0, k));

            double share = from.international
                    ? 0.30 + 0.20 * rng.nextDouble()
                    : 0.20 + 0.25 * rng.nextDouble();
            int total = (int) Math.round(from.arrivingPax * share);
            if (total <= 0) {
                continue;
            }

            double[] weights = new double[k];
            double sumWeights = 0.0;
            for (int i = 0; i < k; i++) {
                weights[i] = rng.nextDouble();
                sumWeights += weights[i];
            }
            if (sumWeights <= 0.0) {
                for (int i = 0; i < k; i++) {
                    weights[i] = 1.0;
                }
                sumWeights = k;
            }
            int[] desired = new int[k];
            int allocated = 0;
            for (int i = 0; i < k; i++) {
                if (i == k - 1) {
                    desired[i] = total - allocated;
                } else {
                    desired[i] = (int) Math.floor(total * weights[i] / sumWeights);
                    allocated += desired[i];
                }
            }

            int[] caps = new int[k];
            double factor = 1.0;
            for (int i = 0; i < k; i++) {
                WorkTurn to = turns.get(chosen.get(i));
                int cap = (int) ((long) to.departingPax * 60L / 100L) - inboundTotal[to.id];
                caps[i] = Math.max(0, cap);
                if (desired[i] > caps[i]) {
                    factor = Math.min(factor, caps[i] / (double) desired[i]);
                }
            }
            if (factor < 1.0) {
                for (int i = 0; i < k; i++) {
                    desired[i] = Math.min(caps[i], (int) Math.floor(desired[i] * factor));
                }
            }
            for (int i = 0; i < k; i++) {
                if (desired[i] > 0) {
                    WorkTurn to = turns.get(chosen.get(i));
                    links.add(new DraftLink(from.id, to.id, desired[i]));
                    inboundTotal[to.id] += desired[i];
                }
            }
        }
        return links;
    }

    // Step 4: hidden truth and the public weather window.
    private static TruthBuild buildTruth(Preset preset, Random rng, List<WorkTurn> turns) {
        WeatherSpec spec = preset.weather();
        WeatherWindow window = null;
        if (spec != null) {
            int start = clamp(spec.start(), 0, 1800);
            int end = clamp(spec.end(), 0, 1800);
            int announcedAt = clamp(start - uniformInt(rng, 0, 30), 0, start);
            window = new WeatherWindow(spec.kind(), start, end, announcedAt);
        }
        Map<Integer, TurnTruth> byTurn = new LinkedHashMap<>();
        for (WorkTurn turn : turns) {
            int delay;
            if (rng.nextDouble() < 0.06) {
                delay = -uniformInt(rng, 5, 20);
            } else {
                double roll = rng.nextDouble();
                if (roll < preset.heavyShare()) {
                    delay = uniformInt(rng, 70, 200);
                } else if (roll < preset.heavyShare() + preset.lateShare()) {
                    double raw = 25.0 * Math.exp(0.5 * rng.nextGaussian());
                    delay = (int) Math.round(clamp(raw, 12.0, 110.0));
                } else {
                    double raw;
                    do {
                        raw = 2.0 + 6.0 * rng.nextGaussian();
                    } while (raw < -12.0 || raw > 18.0);
                    delay = (int) Math.round(raw);
                }
            }

            boolean eligible = spec != null
                    && turn.scheduledArr >= window.start() - 45
                    && turn.scheduledArr <= window.end() + 30;
            int weatherExtra = 0;
            if (eligible && rng.nextDouble() < spec.prob()) {
                weatherExtra = uniformInt(rng, spec.addMin(), spec.addMax());
            }
            delay = Math.min(240, delay + weatherExtra);

            int taxi = uniformInt(rng, 5, 12);
            boolean stormEligible = eligible && window.kind() == WeatherKind.STORM;
            double overrunChance = stormEligible ? 0.20 : 0.12;
            int overrun = 0;
            if (rng.nextDouble() < overrunChance) {
                overrun = uniformInt(rng, 5, stormEligible ? 35 : 30);
            }
            int hold = 0;
            if (window != null && window.kind() == WeatherKind.STORM) {
                if (rng.nextDouble() < 0.5) {
                    hold = uniformInt(rng, 10, 45);
                }
            } else if (window != null && window.kind() == WeatherKind.FOG) {
                if (rng.nextDouble() < 0.3) {
                    hold = uniformInt(rng, 5, 25);
                }
            }
            byTurn.put(turn.id, new TurnTruth(turn.id, delay, taxi, overrun, hold, weatherExtra));
        }
        return new TruthBuild(byTurn, window);
    }

    // Step 5: public ETA updates, only for flights with |delay| >= 5.
    private static List<EtaUpdate> buildEtaUpdates(Random rng, List<WorkTurn> turns, Map<Integer, TurnTruth> truth) {
        List<EtaUpdate> updates = new ArrayList<>();
        for (WorkTurn turn : turns) {
            TurnTruth tt = truth.get(turn.id);
            int absDelay = Math.abs(tt.delayMinutes());
            if (absDelay < 5) {
                continue;
            }
            int trueReady = turn.scheduledArr + tt.delayMinutes() + tt.taxiInMinutes();
            int firstKnown = clamp(turn.scheduledArr - uniformInt(rng, 45, 120), 0, 1800);
            int eta1 = clamp((int) Math.round(turn.scheduledArr + tt.delayMinutes()
                    + rng.nextGaussian() * (0.35 * absDelay + 3.0)), 0, 1800);
            int secondKnown = clamp(turn.scheduledArr + tt.delayMinutes() - uniformInt(rng, 15, 40), 0, 1800);
            if (secondKnown <= firstKnown) {
                secondKnown = firstKnown + 1;
            }
            if (secondKnown > trueReady) {
                secondKnown = trueReady;
            }
            int eta2 = clamp((int) Math.round(turn.scheduledArr + tt.delayMinutes()
                    + rng.nextGaussian() * 4.0), 0, 1800);
            updates.add(new EtaUpdate(turn.id, 1, firstKnown, eta1));
            updates.add(new EtaUpdate(turn.id, 2, secondKnown, eta2));
        }
        return updates;
    }

    // Step 6: gate outages.
    private static List<GateOutage> buildOutages(Preset preset, Random rng) {
        Airport airport = Airport.standard();
        List<GateOutage> outages = new ArrayList<>();
        for (int i = 0; i < preset.outageCount(); i++) {
            Gate gate;
            if (preset.wideHallBOutage() && i == 0) {
                List<Gate> wideHallB = new ArrayList<>();
                for (Gate candidate : airport.gates()) {
                    if (candidate.hall() == Hall.HALL_B && candidate.sizeClass() == SizeClass.WIDE) {
                        wideHallB.add(candidate);
                    }
                }
                gate = wideHallB.get(rng.nextInt(wideHallB.size()));
            } else {
                gate = airport.gates().get(rng.nextInt(airport.gates().size()));
            }
            int start = uniformInt(rng, 120, 700);
            int duration = uniformInt(rng, 60, 240);
            int announcedAt = clamp(start - uniformInt(rng, 0, 30), 0, start);
            outages.add(new GateOutage(gate.id(), start, start + duration, announcedAt));
        }
        outages.sort(Comparator.comparingInt(GateOutage::start).thenComparing(GateOutage::gateId));
        return outages;
    }

    // Step 6: aircraft swaps.
    private static List<AircraftSwap> buildSwaps(Preset preset, Random rng, List<WorkTurn> turns) {
        List<Integer> swapPool = new ArrayList<>();
        for (WorkTurn turn : turns) {
            if (turn.type.sizeClass() != SizeClass.REGIONAL) {
                swapPool.add(turn.id);
            }
        }
        List<Integer> ids = pickDistinct(rng, swapPool, preset.swapCount());
        List<AircraftSwap> swaps = new ArrayList<>();
        for (int id : ids) {
            WorkTurn turn = turns.get(id);
            AircraftType oldType = turn.type;
            SizeClass oldClass = oldType.sizeClass();
            AircraftType newType;
            if (oldClass == SizeClass.NARROW) {
                if (rng.nextDouble() < 0.5) {
                    newType = WIDE_TYPES.get(rng.nextInt(WIDE_TYPES.size()));
                } else {
                    newType = AircraftType.E175;
                }
            } else {
                newType = NARROW_TYPES.get(rng.nextInt(NARROW_TYPES.size()));
            }
            int announcedAt = clamp(turn.scheduledArr - uniformInt(rng, 45, 120), 0, turn.scheduledArr);
            int oldScheduledDep = turn.scheduledDep;
            int oldArrivingPax = turn.arrivingPax;
            int oldDepartingPax = turn.departingPax;
            turn.arrivingPax = rescalePax(turn.arrivingPax, oldType.seats(), newType.seats());
            turn.departingPax = rescalePax(turn.departingPax, oldType.seats(), newType.seats());
            turn.type = newType;
            // A larger replacement needs more ground time; the departure is announced with the swap.
            if (turn.scheduledDep - turn.scheduledArr < newType.minTurnMinutes()) {
                turn.scheduledDep = turn.scheduledArr + newType.minTurnMinutes();
            }
            swaps.add(new AircraftSwap(id, oldType, oldClass, newType, newType.sizeClass(), announcedAt,
                    oldScheduledDep, oldArrivingPax, oldDepartingPax));
        }
        swaps.sort(Comparator.comparingInt(AircraftSwap::turnId));
        return swaps;
    }

    // Step 6: cancellations, kept disjoint from swapped turns.
    private static List<Cancellation> buildCancellations(
            Preset preset, Random rng, List<WorkTurn> turns, Set<Integer> swappedIds) {
        List<Integer> pool = new ArrayList<>();
        for (WorkTurn turn : turns) {
            if (!swappedIds.contains(turn.id)) {
                pool.add(turn.id);
            }
        }
        List<Integer> ids = pickDistinct(rng, pool, preset.cancelCount());
        List<Cancellation> cancellations = new ArrayList<>();
        for (int id : ids) {
            WorkTurn turn = turns.get(id);
            int announcedAt = clamp(turn.scheduledArr - uniformInt(rng, 30, 120), 0, turn.scheduledArr);
            cancellations.add(new Cancellation(id, announcedAt));
        }
        cancellations.sort(Comparator.comparingInt(Cancellation::turnId));
        return cancellations;
    }

    private static List<Link> trimLinks(List<DraftLink> draftLinks, List<WorkTurn> turns, Set<Integer> cancelledIds) {
        int n = turns.size();
        List<Link> candidates = new ArrayList<>();
        for (DraftLink draft : draftLinks) {
            if (cancelledIds.contains(draft.from()) || cancelledIds.contains(draft.to())) {
                continue;
            }
            WorkTurn from = turns.get(draft.from());
            WorkTurn to = turns.get(draft.to());
            int gap = to.scheduledDep - from.scheduledArr;
            if (gap < 75 || gap > 300) {
                continue;
            }
            candidates.add(new Link(draft.from(), draft.to(), draft.pax()));
        }

        int[] inSum = new int[n];
        int[] outSum = new int[n];
        for (Link link : candidates) {
            inSum[link.toTurn()] += link.pax();
            outSum[link.fromTurn()] += link.pax();
        }
        int[] inCap = new int[n];
        int[] outCap = new int[n];
        for (WorkTurn turn : turns) {
            inCap[turn.id] = (int) ((long) turn.departingPax * 60L / 100L);
            outCap[turn.id] = (int) ((long) turn.arrivingPax * 85L / 100L);
        }

        List<Link> trimmed = new ArrayList<>();
        for (Link link : candidates) {
            long pax = link.pax();
            if (inSum[link.toTurn()] > inCap[link.toTurn()]) {
                pax = pax * inCap[link.toTurn()] / inSum[link.toTurn()];
            }
            if (outSum[link.fromTurn()] > outCap[link.fromTurn()]) {
                pax = pax * outCap[link.fromTurn()] / outSum[link.fromTurn()];
            }
            if (pax > 0) {
                trimmed.add(new Link(link.fromTurn(), link.toTurn(), (int) pax));
            }
        }
        trimmed.sort(Comparator.comparingInt(Link::fromTurn).thenComparingInt(Link::toTurn));
        return trimmed;
    }

    private static int rescalePax(int oldPax, int oldSeats, int newSeats) {
        long scaled = Math.round(oldPax * (double) newSeats / oldSeats);
        return (int) Math.max(0L, Math.min(newSeats, scaled));
    }

    private static List<Integer> pickDistinct(Random rng, List<Integer> source, int count) {
        if (count < 0 || count > source.size()) {
            throw new IllegalStateException("not enough turns to pick " + count + " events");
        }
        List<Integer> pool = new ArrayList<>(source);
        for (int i = 0; i < count; i++) {
            int j = i + rng.nextInt(pool.size() - i);
            Collections.swap(pool, i, j);
        }
        return new ArrayList<>(pool.subList(0, count));
    }

    private static int roundTo5(double value) {
        return (int) Math.round(value / 5.0) * 5;
    }

    private static int uniformInt(Random rng, int min, int max) {
        return min + rng.nextInt(max - min + 1);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record TruthBuild(Map<Integer, TurnTruth> byTurn, WeatherWindow window) {
    }

    private record DraftLink(int from, int to, int pax) {
    }

    private static final class WorkTurn {
        final int id;
        final Airline airline;
        final boolean international;
        final String inboundNo;
        final String outboundNo;
        final String origin;
        final String destination;
        final int scheduledArr;
        final Hall homeHall;
        AircraftType type;
        int scheduledDep;
        int arrivingPax;
        int departingPax;

        WorkTurn(int id, Airline airline, AircraftType type, boolean international,
                 String inboundNo, String outboundNo, String origin, String destination,
                 int scheduledArr, int scheduledDep, Hall homeHall) {
            this.id = id;
            this.airline = airline;
            this.type = type;
            this.international = international;
            this.inboundNo = inboundNo;
            this.outboundNo = outboundNo;
            this.origin = origin;
            this.destination = destination;
            this.scheduledArr = scheduledArr;
            this.scheduledDep = scheduledDep;
            this.homeHall = homeHall;
        }

        Turn toTurn() {
            return new Turn(id, airline, type, type.sizeClass(), international, inboundNo, outboundNo,
                    origin, destination, scheduledArr, scheduledDep, arrivingPax, departingPax, homeHall);
        }
    }
}
