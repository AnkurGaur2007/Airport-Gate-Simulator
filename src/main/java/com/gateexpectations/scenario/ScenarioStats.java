package com.gateexpectations.scenario;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

/** Summary statistics used by scenario-info and selfcheck. */
public record ScenarioStats(
        int turns,
        double internationalShare,
        int arrivingPassengers,
        int departingPassengers,
        double meanLoadFactor,
        int transferLinks,
        int transferPassengers,
        double meanLateness,
        double medianLateness,
        double p95Lateness,
        int laterThan15,
        int weatherAffected,
        int outages,
        int swaps,
        int cancellations,
        int scheduledPeak,
        int truePeak,
        int scheduledOverlapPairs) {

    public static ScenarioStats of(Scenario scenario, ScenarioTruth truth) {
        List<Turn> turns = scenario.turns();
        int n = turns.size();
        if (n == 0) {
            throw new IllegalArgumentException("scenario has no turns");
        }

        int international = 0;
        int arriving = 0;
        int departing = 0;
        long paxTotal = 0;
        long seatTotal = 0;
        int laterThan15 = 0;
        int[] delays = new int[n];
        long delaySum = 0;
        for (int i = 0; i < n; i++) {
            Turn turn = turns.get(i);
            if (turn.international()) {
                international++;
            }
            arriving += turn.arrivingPax();
            departing += turn.departingPax();
            paxTotal += turn.arrivingPax() + turn.departingPax();
            seatTotal += 2L * turn.type().seats();
            int delay = truth.forTurn(turn.id()).delayMinutes();
            delays[i] = delay;
            delaySum += delay;
            if (delay > 15) {
                laterThan15++;
            }
        }

        Arrays.sort(delays);
        double meanLateness = delaySum / (double) n;
        double medianLateness = n % 2 == 1
                ? delays[n / 2]
                : (delays[n / 2 - 1] + delays[n / 2]) / 2.0;
        int p95Index = Math.max(0, Math.min(n - 1, (int) Math.ceil(0.95 * n) - 1));
        double p95Lateness = delays[p95Index];

        int transferPax = 0;
        for (Link link : scenario.links()) {
            transferPax += link.pax();
        }

        int weatherAffected = 0;
        for (Turn turn : turns) {
            if (truth.forTurn(turn.id()).weatherExtraMinutes() > 0) {
                weatherAffected++;
            }
        }

        List<int[]> scheduledIntervals = new ArrayList<>();
        List<int[]> trueIntervals = new ArrayList<>();
        Set<Integer> cancelled = new HashSet<>();
        for (Cancellation cancellation : scenario.cancellations()) {
            cancelled.add(cancellation.turnId());
        }
        for (Turn turn : turns) {
            scheduledIntervals.add(new int[]{turn.scheduledArr(), turn.scheduledDep()});
            if (cancelled.contains(turn.id())) {
                continue;
            }
            TurnTruth tt = truth.forTurn(turn.id());
            int ready = tt.readyForGate(turn);
            int computedPushback = ready + tt.trueTurn(turn);
            int pushback = computedPushback
                    + (scenario.inWeatherWindow(computedPushback) ? tt.holdMinutes() : 0);
            trueIntervals.add(new int[]{ready, pushback});
        }

        return new ScenarioStats(
                n,
                international / (double) n,
                arriving,
                departing,
                seatTotal == 0 ? 0.0 : paxTotal / (double) seatTotal,
                scenario.links().size(),
                transferPax,
                meanLateness,
                medianLateness,
                p95Lateness,
                laterThan15,
                weatherAffected,
                scenario.gateOutages().size(),
                scenario.aircraftSwaps().size(),
                scenario.cancellations().size(),
                peak(scheduledIntervals),
                peak(trueIntervals),
                overlapPairs(scheduledIntervals));
    }

    private static int peak(List<int[]> intervals) {
        TreeMap<Integer, Integer> delta = new TreeMap<>();
        for (int[] interval : intervals) {
            if (interval[1] <= interval[0]) {
                continue;
            }
            delta.merge(interval[0], 1, Integer::sum);
            delta.merge(interval[1], -1, Integer::sum);
        }
        int current = 0;
        int max = 0;
        for (int change : delta.values()) {
            current += change;
            if (current > max) {
                max = current;
            }
        }
        return max;
    }

    private static int overlapPairs(List<int[]> intervals) {
        int pairs = 0;
        for (int i = 0; i < intervals.size(); i++) {
            int[] a = intervals.get(i);
            for (int j = i + 1; j < intervals.size(); j++) {
                int[] b = intervals.get(j);
                if (a[0] < b[1] && b[0] < a[1]) {
                    pairs++;
                }
            }
        }
        return pairs;
    }
}
