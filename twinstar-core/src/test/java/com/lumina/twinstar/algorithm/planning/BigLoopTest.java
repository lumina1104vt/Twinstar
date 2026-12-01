package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.TestGraphs;
import com.lumina.twinstar.algorithm.cache.Scc;
import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.OrderMode;
import com.lumina.twinstar.algorithm.model.Overlay;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A loop of more than {@link Scc#EXACT_LIMIT} items is iterated in integers, not solved in fractions
 * (a modpack with a loop of 560 items never finished building).
 */
@Timeout(60)
class BigLoopTest {
    static final int SIZE = Scc.EXACT_LIMIT + 40;
    /** items 1 … SIZE form the ring; this one is the ore the ring takes in */
    static final int ORE = SIZE + 1;

    /** item i → item i+1, the last back to item 1; item 1 also takes an ore, so the ring makes more than it eats */
    private static TestGraphs ring() {
        TestGraphs g = new TestGraphs();
        for (int i = 1; i <= SIZE; i++) {
            int from = i == 1 ? SIZE : i - 1;
            int to = i;
            if (i == 1)
                g.pattern(b -> b.input(from, 1).input(ORE, 1).output(to, 4));
            else
                g.pattern(b -> b.input(from, 1).output(to, 1));
        }
        return g;
    }

    @Test
    void aBigGrowingLoopIsPlanned() {
        TestGraphs g = ring().stock(ORE, 1_000_000).stock(SIZE, 1);
        Snapshot s = g.flush();
        assertEquals(1, s.sccCount());
        assertEquals(SIZE, s.sccAt(0).memberCount());

        OrderResult r = Planner.order(s, g.stockSnapshot(), SIZE / 2, Amount.of(100), OrderMode.EXACT,
                Amount.of(BigInteger.ONE.shiftLeft(64)), new Overlay(), Deadline.startingNow());
        Plan p = assertInstanceOf(OrderResult.Accepted.class, r).plan();
        assertTrue(p.isComplete(), p.toString());
        // 100 of a member: ceil(100 / (4 − 1)) = 34 rounds of the ring cover them and what goes round
        assertEquals(Amount.of(34), p.patternTimes.get(0));
    }

    @Test
    void theJobGetsAnOrderThatNeverLacksAnything() {
        TestGraphs g = ring().stock(ORE, 1_000_000).stock(SIZE, 1);
        Snapshot s = g.flush();
        Plan p = Planner.plan(s, g.stockSnapshot(), SIZE / 2, Amount.of(100), new Overlay(), Deadline.NONE);
        assertTrue(p.isComplete(), p.toString());
        CycleContract order = p.contracts.get(DemandPass.JOB_ORDER);
        assertTrue(order != null, "no order for the job");
        java.util.Map<Integer, BigInteger> held = new java.util.HashMap<>();
        p.pulled.forEach((item, a) -> held.put(item, a.bigValue()));
        java.util.Map<Integer, BigInteger> ran = new java.util.HashMap<>();
        for (int step = 0; step < order.patterns().length; step++) {
            var pat = s.pattern(order.patterns()[step]);
            BigInteger n = order.batches()[step].bigValue();
            for (int slot = 0; slot < pat.inputCount(); slot++) {
                BigInteger left = held.merge(pat.inputItem(slot), pat.inputAmount(slot).bigValue().multiply(n).negate(), BigInteger::add);
                assertTrue(left.signum() >= 0, "step " + step + " lacks item " + pat.inputItem(slot));
            }
            for (int o = 0; o < pat.outputCount(); o++)
                held.merge(pat.outputItem(o), pat.outputAmount(o).bigValue().multiply(n), BigInteger::add);
            ran.merge(order.patterns()[step], n, BigInteger::add);
        }
        p.patternTimes.forEach((id, a) -> assertEquals(a.bigValue(), ran.get(id), "runs of " + id));
    }

    @Test
    void aTemplateGivenBackIsThereBeforeTheRunThatUsesIt() {
        TestGraphs g = new TestGraphs();
        int template = 1;
        // template (given back) + ore → one more of it: the run needs one in hand already
        g.pattern(b -> b.input(template, Amount.ONE, com.lumina.twinstar.algorithm.model.InputKind.CONTAINER, 0, new int[0]).input(2, 1).output(template, 1));
        Snapshot s = g.stock(2, 10).flush();
        BackwardSchedule order = new BackwardSchedule(s, new int[]{0}, item -> item == template ? 0 : -1, 1);
        Amount[] runs = {Amount.of(5)};
        assertTrue(order.find(runs, new Amount[]{Amount.ZERO}, Deadline.NONE) == null, "ordered without a template");
        var steps = order.find(runs, new Amount[]{Amount.ONE}, Deadline.NONE);
        assertTrue(steps != null);
        assertEquals(Amount.ONE, order.needed(steps)[0]);
    }

    @Test
    void runsCoverTheDemandAndWhatTheLoopEats() {
        Snapshot s = ring().stock(ORE, 1_000_000).flush();
        Scc scc = s.sccAt(0);
        Amount[] demand = new Amount[SIZE];
        java.util.Arrays.fill(demand, Amount.ZERO);
        demand[scc.memberIndex(SIZE)] = Amount.of(BigInteger.TEN.pow(30));
        Amount[] runs = CycleSolver.runs(scc, demand);
        for (int i = 0; i < SIZE; i++) {
            BigInteger net = BigInteger.ZERO;
            for (int j = 0; j < scc.patternCount(); j++)
                net = net.add(scc.net(i, j).floor().multiply(runs[j].bigValue()));
            assertTrue(net.compareTo(demand[i].bigValue()) >= 0, "member " + scc.member(i));
        }
    }
}
