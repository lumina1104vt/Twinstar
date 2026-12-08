package com.lumina.twinstar.algorithm.execution;

import com.lumina.twinstar.algorithm.TestGraphs;
import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.InputKind;
import com.lumina.twinstar.algorithm.model.Overlay;
import com.lumina.twinstar.algorithm.model.Pattern;
import com.lumina.twinstar.algorithm.planning.Plan;
import com.lumina.twinstar.algorithm.planning.Planner;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A tank takes a circuit or its substitute, an emitter takes the circuit only: the substitute in storage goes first. */
class StandInsTest {
    private static final int ORE = 1, CIRCUIT = 2, OTHER = 3, TANK = 4, EMITTER = 5, GOAL = 6;

    @Test
    void theSubstituteThePlanCountedOnIsUsedFirst() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(ORE, 1).output(CIRCUIT, 1));
        g.pattern(b -> b.input(CIRCUIT, Amount.of(4), InputKind.CONSUME, 0, new int[]{CIRCUIT, OTHER}).output(TANK, 1)
                .allowSubst(true));
        g.pattern(b -> b.input(CIRCUIT, 96).output(EMITTER, 1));
        g.pattern(b -> b.input(TANK, 3).input(EMITTER, 2).output(GOAL, 1));
        g.stock(ORE, 1000).stock(CIRCUIT, 8).stock(OTHER, 1);
        Snapshot s = g.flush();
        Plan p = Planner.plan(s, g.stockSnapshot(), GOAL, Amount.ONE, new Overlay(), Deadline.NONE);
        assertTrue(p.isComplete(), p.toString());
        assertEquals(Amount.ONE, p.standIns.get(CIRCUIT).get(OTHER), p.toString());

        // the tank's runs before the emitter's: the order that used to strand the substitute
        Map<Integer, Amount> inv = new HashMap<>();
        p.pulled.forEach((item, a) -> inv.merge(item, a, Amount::add));
        StandIns standIns = new StandIns(p.standIns);
        for (int output : new int[]{CIRCUIT, TANK, EMITTER, GOAL})
            for (int id : p.patternTimes.keys()) {
                Pattern pat = s.pattern(id);
                if (pat.outputItem(0) != output)
                    continue;
                for (long run = 0; run < p.patternTimes.get(id).longValue(); run++) {
                    for (int slot = 0; slot < pat.inputCount(); slot++) {
                        Amount got = Amount.ZERO;
                        for (StandIns.Take t : standIns.take(pat, slot, pat.inputAmount(slot), item -> inv
                                .getOrDefault(item, Amount.ZERO).sub(standIns.heldFrom(pat, item)).clampNonNegative())) {
                            inv.merge(t.item(), Amount.ZERO.sub(t.amount()), Amount::add);
                            got = got.add(t.amount());
                        }
                        assertEquals(pat.inputAmount(slot), got, "short for " + output + " with " + inv);
                    }
                    inv.merge(output, pat.outputAmount(0), Amount::add);
                }
            }
        assertEquals(Amount.ONE, inv.get(GOAL));
    }

    @Test
    void aRefusedPushLeavesItStillToStandIn() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(CIRCUIT, Amount.of(4), InputKind.CONSUME, 0, new int[]{CIRCUIT, OTHER}).output(TANK, 1)
                .allowSubst(true));
        g.pattern(b -> b.input(OTHER, 1).output(EMITTER, 1));
        Snapshot s = g.flush();
        var planned = new com.lumina.twinstar.algorithm.model.AmountMap();
        planned.add(OTHER, Amount.ONE);
        StandIns standIns = new StandIns(Map.of(CIRCUIT, planned));
        // another pattern may not touch it meanwhile
        assertEquals(Amount.ONE, standIns.heldFrom(s.pattern(1), OTHER));
        assertEquals(Amount.ZERO, standIns.heldFrom(s.pattern(0), OTHER));
        List<StandIns.Take> took = standIns.take(s.pattern(0), 0, Amount.of(4), item -> Amount.of(10));
        assertEquals(List.of(new StandIns.Take(OTHER, Amount.ONE), new StandIns.Take(CIRCUIT, Amount.of(3))), took);
        assertEquals(Amount.ZERO, standIns.heldFrom(s.pattern(1), OTHER));
        standIns.giveBack(CIRCUIT, OTHER, Amount.ONE);
        standIns.giveBack(CIRCUIT, OTHER, Amount.of(5));     // never more than the plan's
        assertEquals(Amount.ONE, standIns.heldFrom(s.pattern(1), OTHER));
    }
}
