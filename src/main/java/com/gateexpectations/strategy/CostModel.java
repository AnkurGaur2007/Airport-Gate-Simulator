package com.gateexpectations.strategy;

import com.gateexpectations.layout.Airport;
import com.gateexpectations.layout.Gate;
import com.gateexpectations.score.ScoringConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Shared predicted-cost model for Greedy and DP. */
public final class CostModel {
    /** Predicted use of a gate by one turn. */
    public record Use(String gate, boolean remote, int dock, int push) {
        public Use {
            Objects.requireNonNull(gate, "gate");
        }
    }

    /** Forecast of predicted uses and gate free times after a set of assignments. */
    public record Forecast(Map<Integer, Use> uses, Map<String, Integer> freeAt) {
    }

    private record LinkTerm(int partnerTime, double walkCost, double missedCost, double required) {
    }

    /** Precomputed cost of one turn on one gate for a fixed partner reference. */
    public static final class PreparedOption {
        private final String gate;
        private final boolean remote;
        private final double baseCost;
        private final double waitRate;
        private final int plannedReady;
        private final int scheduledDep;
        private final int minTurn;
        private final int deplane;
        private final LinkTerm[] incoming;
        private final LinkTerm[] outgoing;

        private PreparedOption(String gate, boolean remote, double baseCost, double waitRate,
                               int plannedReady, int scheduledDep, int minTurn, int deplane,
                               LinkTerm[] incoming, LinkTerm[] outgoing) {
            this.gate = gate;
            this.remote = remote;
            this.baseCost = baseCost;
            this.waitRate = waitRate;
            this.plannedReady = plannedReady;
            this.scheduledDep = scheduledDep;
            this.minTurn = minTurn;
            this.deplane = deplane;
            this.incoming = incoming;
            this.outgoing = outgoing;
        }

        public String gate() {
            return gate;
        }

        public boolean remote() {
            return remote;
        }

        public double cost(int freeTime) {
            int dock = remote ? plannedReady : Math.max(plannedReady, freeTime);
            int wait = remote ? 0 : dock - plannedReady;
            int push = Math.max(scheduledDep, dock + minTurn);
            double cost = baseCost + wait * waitRate;
            for (LinkTerm term : incoming) {
                int available = push - term.partnerTime - deplane;
                cost += available < term.required ? term.missedCost : term.walkCost;
            }
            for (LinkTerm term : outgoing) {
                int available = term.partnerTime - dock - deplane;
                cost += available < term.required ? term.missedCost : term.walkCost;
            }
            return cost;
        }
    }

    /** Precompute the cost of putting turn x on gate for the given partner reference. */
    public PreparedOption prepareOption(TurnView x, String gate, Map<Integer, Use> reference) {
        boolean remote = Airport.REMOTE_ID.equals(gate);
        double arriveMeters;
        double departMeters;
        if (remote) {
            arriveMeters = Airport.REMOTE_WALK_METERS;
            departMeters = Airport.REMOTE_WALK_METERS;
        } else {
            Gate contact = airport.gate(gate);
            int homeMeters = airport.gateToHome(contact, x.homeHall());
            arriveMeters = homeMeters;
            departMeters = homeMeters;
        }
        if (x.international()) {
            arriveMeters += config.borderHallMeters();
        }
        double base = (x.arrivingPax() * arriveMeters + x.departingPax() * departMeters)
                / Airport.WALK_METERS_PER_MINUTE * config.walkWeight();
        if (remote) {
            base += config.busPenalty() * (x.arrivingPax() + x.departingPax());
        }
        String current = view.currentAssignments().get(x.turnId());
        if (view.announced().contains(x.turnId()) && current != null && !current.equals(gate)) {
            base += config.gateChangePenalty() * x.arrivingPax();
        }
        List<LinkTerm> in = new ArrayList<>();
        for (LinkView link : incoming.getOrDefault(x.turnId(), List.of())) {
            Use partner = knownUse(link.fromTurn(), reference);
            if (partner != null) {
                in.add(linkTerm(partner.gate(), gate, link.pax(), partner.dock()));
            }
        }
        List<LinkTerm> out = new ArrayList<>();
        for (LinkView link : outgoing.getOrDefault(x.turnId(), List.of())) {
            Use partner = knownUse(link.toTurn(), reference);
            if (partner != null) {
                out.add(linkTerm(gate, partner.gate(), link.pax(), partner.push()));
            }
        }
        return new PreparedOption(gate, remote, base,
                (x.arrivingPax() + x.departingPax()) * config.delayWeight(),
                x.plannedReady(), x.scheduledDep(), x.minTurnMinutes(), config.deplaneMinutes(),
                in.toArray(new LinkTerm[0]), out.toArray(new LinkTerm[0]));
    }

    private LinkTerm linkTerm(String inboundGate, String outboundGate, int pax, int partnerTime) {
        double meters = connectionDistanceMeters(inboundGate, outboundGate);
        double walkMinutes = meters / Airport.WALK_METERS_PER_MINUTE;
        double required = walkMinutes + config.minConnectionBufferMinutes();
        double walkCost = walkMinutes * pax * config.walkWeight();
        double missedCost = pax * config.missedConnectionPenalty();
        return new LinkTerm(partnerTime, walkCost, missedCost, required);
    }

    private final StrategyView view;
    private final Airport airport;
    private final ScoringConfig config;
    private final Map<Integer, DockedView> docked = new HashMap<>();
    private final Map<Integer, CompletedView> completed = new HashMap<>();
    private final Map<Integer, List<LinkView>> incoming = new HashMap<>();
    private final Map<Integer, List<LinkView>> outgoing = new HashMap<>();
    private final Map<String, Integer> baseFree = new LinkedHashMap<>();

    public CostModel(StrategyView view) {
        this.view = Objects.requireNonNull(view, "view");
        this.airport = view.airport();
        this.config = view.config();
        for (DockedView d : view.dockedTurns()) {
            docked.put(d.turnId(), d);
        }
        for (CompletedView c : view.completedTurns()) {
            completed.put(c.turnId(), c);
        }
        for (LinkView link : view.links()) {
            incoming.computeIfAbsent(link.toTurn(), k -> new ArrayList<>()).add(link);
            outgoing.computeIfAbsent(link.fromTurn(), k -> new ArrayList<>()).add(link);
        }
        for (Gate gate : airport.gates()) {
            baseFree.put(gate.id(), 0);
        }
        for (CompletedView c : view.completedTurns()) {
            if (!c.remote() && baseFree.containsKey(c.gate())) {
                baseFree.merge(c.gate(), c.clearUntil(), Math::max);
            }
        }
        for (DockedView d : view.dockedTurns()) {
            if (!d.remote() && baseFree.containsKey(d.gate())) {
                baseFree.merge(d.gate(), d.estimatedPushback() + d.clearanceMinutes(), Math::max);
            }
        }
    }

    public StrategyView view() {
        return view;
    }

    public Map<String, Integer> baseFreeTimes() {
        return new LinkedHashMap<>(baseFree);
    }

    /** Compatible gates in airport order; closed or announced-closed gates are skipped unless ignored. */
    public List<String> usableCompatibleGates(TurnView turn, boolean ignoreClosed) {
        List<String> result = new ArrayList<>();
        for (Gate gate : airport.gates()) {
            if (!ignoreClosed && view.closedOrAnnouncedClosedGates().contains(gate.id())) {
                continue;
            }
            if (airport.canUse(gate, turn.sizeClass(), turn.international())) {
                result.add(gate.id());
            }
        }
        return result;
    }

    /** K lowest immediate-cost compatible gates (ties keep airport order); K >= size means all. */
    public List<String> cheapestCompatibleGates(TurnView turn, int k, Map<Integer, Use> reference) {
        List<String> gates = usableCompatibleGates(turn, false);
        List<GateCost> scored = new ArrayList<>();
        for (String gate : gates) {
            scored.add(new GateCost(gate, costFor(turn, gate, baseFree.getOrDefault(gate, 0), reference)));
        }
        scored.sort(Comparator.comparingDouble(GateCost::cost));
        int limit = Math.min(Math.max(k, 0), scored.size());
        List<String> result = new ArrayList<>();
        for (int i = 0; i < limit; i++) {
            result.add(scored.get(i).gate());
        }
        return result;
    }

    /**
     * Predicted cost of putting turn x on gate g. Only the free time of g is needed for wait and
     * predicted times; transfer coupling uses known partner gates/times from history or reference.
     */
    public double costFor(TurnView x, String gate, int gateFreeTime, Map<Integer, Use> reference) {
        boolean remote = Airport.REMOTE_ID.equals(gate);
        double arriveMeters;
        double departMeters;
        if (remote) {
            arriveMeters = Airport.REMOTE_WALK_METERS;
            departMeters = Airport.REMOTE_WALK_METERS;
        } else {
            Gate contact = airport.gate(gate);
            int homeMeters = airport.gateToHome(contact, x.homeHall());
            arriveMeters = homeMeters;
            departMeters = homeMeters;
        }
        if (x.international()) {
            arriveMeters += config.borderHallMeters();
        }
        double cost = (x.arrivingPax() * arriveMeters + x.departingPax() * departMeters)
                / Airport.WALK_METERS_PER_MINUTE * config.walkWeight();
        if (remote) {
            cost += config.busPenalty() * (x.arrivingPax() + x.departingPax());
        }

        int dock = remote ? x.plannedReady() : Math.max(x.plannedReady(), gateFreeTime);
        int wait = remote ? 0 : Math.max(0, dock - x.plannedReady());
        int push = Math.max(x.scheduledDep(), dock + x.minTurnMinutes());
        cost += wait * (x.arrivingPax() + x.departingPax()) * config.delayWeight();

        for (LinkView link : incoming.getOrDefault(x.turnId(), List.of())) {
            Use partner = knownUse(link.fromTurn(), reference);
            if (partner != null) {
                cost += transferCost(partner.gate(), gate, link.pax(), partner.dock(), push);
            }
        }
        for (LinkView link : outgoing.getOrDefault(x.turnId(), List.of())) {
            Use partner = knownUse(link.toTurn(), reference);
            if (partner != null) {
                cost += transferCost(gate, partner.gate(), link.pax(), dock, partner.push());
            }
        }

        String current = view.currentAssignments().get(x.turnId());
        if (view.announced().contains(x.turnId()) && current != null && !current.equals(gate)) {
            cost += config.gateChangePenalty() * x.arrivingPax();
        }
        return cost;
    }

    private Use knownUse(int turnId, Map<Integer, Use> reference) {
        CompletedView done = completed.get(turnId);
        if (done != null) {
            return new Use(done.gate(), done.remote(), done.dockAt(), done.pushAt());
        }
        DockedView locked = docked.get(turnId);
        if (locked != null) {
            return new Use(locked.gate(), locked.remote(), locked.dockAt(), locked.estimatedPushback());
        }
        Use use = reference.get(turnId);
        if (use != null) {
            return use;
        }
        String current = view.currentAssignments().get(turnId);
        if (current != null) {
            TurnView partner = null;
            for (TurnView candidate : view.unlockedTurns()) {
                if (candidate.turnId() == turnId) {
                    partner = candidate;
                    break;
                }
            }
            if (partner != null) {
                boolean remote = Airport.REMOTE_ID.equals(current);
                int dock = remote ? partner.plannedReady() : Math.max(partner.plannedReady(), baseFree.getOrDefault(current, 0));
                int push = Math.max(partner.scheduledDep(), dock + partner.minTurnMinutes());
                return new Use(current, remote, dock, push);
            }
        }
        return null;
    }

    /** Transfer walk or missed-connection penalty for one link. */
    public double transferCost(String inboundGate, String outboundGate, int pax, int dockIn, int pushOut) {
        double meters = connectionDistanceMeters(inboundGate, outboundGate);
        double walkMinutes = meters / Airport.WALK_METERS_PER_MINUTE;
        int available = pushOut - dockIn - config.deplaneMinutes();
        double required = walkMinutes + config.minConnectionBufferMinutes();
        if (available < required) {
            return pax * config.missedConnectionPenalty();
        }
        return walkMinutes * pax * config.walkWeight();
    }

    public double connectionDistanceMeters(String gateA, String gateB) {
        if (Airport.REMOTE_ID.equals(gateA) || Airport.REMOTE_ID.equals(gateB)) {
            return Airport.REMOTE_WALK_METERS;
        }
        return airport.gateToGate(airport.gate(gateA), airport.gate(gateB));
    }

    /** Forecast predicted uses and free times for the given ordered turns and assignments. */
    public static Forecast forecast(List<TurnView> ordered, Map<Integer, String> assignments,
                                   Map<String, Integer> baseFree) {
        Map<String, Integer> free = new LinkedHashMap<>(baseFree);
        Map<Integer, Use> uses = new LinkedHashMap<>();
        for (TurnView turn : ordered) {
            String gate = assignments.get(turn.turnId());
            if (gate == null) {
                continue;
            }
            boolean remote = Airport.REMOTE_ID.equals(gate);
            int dock;
            int push;
            if (remote) {
                dock = turn.plannedReady();
                push = Math.max(turn.scheduledDep(), dock + turn.minTurnMinutes());
            } else {
                int freeAt = free.getOrDefault(gate, 0);
                dock = Math.max(turn.plannedReady(), freeAt);
                push = Math.max(turn.scheduledDep(), dock + turn.minTurnMinutes());
                free.put(gate, push + turn.clearanceMinutes());
            }
            uses.put(turn.turnId(), new Use(gate, remote, dock, push));
        }
        return new Forecast(uses, free);
    }

    public Map<Integer, Use> referenceFromAssignments(List<TurnView> ordered, Map<Integer, String> assignments) {
        return forecast(ordered, assignments, baseFree).uses();
    }

    private record GateCost(String gate, double cost) {
    }
}
