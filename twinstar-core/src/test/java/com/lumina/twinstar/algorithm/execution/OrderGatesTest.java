package com.lumina.twinstar.algorithm.execution;

import com.lumina.twinstar.algorithm.TestGraphs;
import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.InputKind;
import com.lumina.twinstar.algorithm.model.Overlay;
import com.lumina.twinstar.algorithm.model.Pattern;
import com.lumina.twinstar.algorithm.planning.CycleContract;
import com.lumina.twinstar.algorithm.planning.Plan;
import com.lumina.twinstar.algorithm.planning.Planner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Jobs run with machines that finish in any order: whatever may start (the gates) starts, in random pieces, and its
 * products come back at random later. A planned job must always get through.
 */
@Timeout(300)
class OrderGatesTest {

    @Test
    void aPlannedJobGetsThroughWhateverFinishesFirst() {
        Random r = new Random(3);
        int planned = 0, withOrders = 0, stuckWithout = 0;
        for (int round = 0; round < 6000 && withOrders < 500; round++) {
            TestGraphs g = graph(r);
            Snapshot s = g.flush();
            Plan p = Planner.plan(s, g.stockSnapshot(), TARGET, Amount.of(1 + r.nextInt(30)), new Overlay(), Deadline.NONE);
            if (!p.isComplete())
                continue;
            planned++;
            if (p.contracts.isEmpty())
                continue;
            withOrders++;
            for (int run = 0; run < 8; run++) {
                String stuck = run(p, s, true, new Random(round * 31L + run));
                int at = round;
                assertEquals(null, stuck, () -> "round " + at + ": " + p + " contracts " + p.contracts);
            }
            // the same jobs without the gates, to see that these jobs do need them
            for (int run = 0; run < 8; run++)
                if (run(p, s, false, new Random(round * 31L + run)) != null) {
                    stuckWithout++;
                    break;
                }
        }
        System.out.println("planned " + planned + ", with a loop order " + withOrders + ", stuck without gates " + stuckWithout);
        assertTrue(withOrders >= 300, "too few jobs with a loop: " + withOrders);
        assertTrue(stuckWithout > 0, "none of these jobs needed the gates, the test shows nothing");
    }

    private static final int RAW = 10, TOOL = 11, TARGET = 9;

    /** a loop of items 1…n fed with raw material, steps after it that take from it, a template some borrow */
    private static TestGraphs graph(Random r) {
        TestGraphs g = new TestGraphs();
        int n = 2 + r.nextInt(3);
        for (int i = 1; i <= n; i++) {
            int item = i, prev = i == 1 ? n : i - 1;
            long take = 1 + r.nextInt(2), make = i == 1 ? 3 + r.nextInt(3) : 1 + r.nextInt(2);
            boolean raw = r.nextBoolean(), template = r.nextInt(5) == 0;
            g.pattern(b -> {
                b.input(prev, take).output(item, make);
                if (raw)
                    b.input(RAW, 1);
                if (template)
                    b.input(TOOL, Amount.ONE, InputKind.CONTAINER, 0, new int[0]);
            });
        }
        // two steps outside the loop that take loop items, and the target that takes both
        for (int out = 7; out <= 8; out++) {
            int item = out, a = 1 + r.nextInt(n), b2 = 1 + r.nextInt(n);
            long x = 1 + r.nextInt(3), y = 1 + r.nextInt(2);
            boolean eatsTemplate = r.nextInt(6) == 0;
            g.pattern(b -> {
                b.input(a, x);
                if (b2 != a)
                    b.input(b2, y);
                if (eatsTemplate)
                    b.input(TOOL, 1);
                b.output(item, 1);
            });
        }
        int extra = 1 + r.nextInt(n);
        g.pattern(b -> b.input(7, 1).input(8, 1 + r.nextInt(2)).input(extra, 1).output(TARGET, 1));
        g.stock(RAW, 1_000_000);
        g.stock(1 + r.nextInt(n), 1 + r.nextInt(4));
        g.stock(TOOL, 1 + r.nextInt(3));
        return g;
    }

    private record Coming(int item, Amount amount) {
    }

    /** null: all ran; else what was left when nothing could move any more. */
    private static String run(Plan p, Snapshot s, boolean gated, Random r) {
        Map<Integer, Amount> inv = new HashMap<>();
        p.pulled.forEach((item, a) -> inv.merge(item, a, Amount::add));
        Map<Integer, Amount> left = new HashMap<>();
        p.patternTimes.forEach(left::put);
        int[] patterns = p.patternTimes.keys();
        Map<Integer, CycleContract> contracts = gated ? p.contracts : Map.of();
        OrderGates gates = new OrderGates(contracts, s, patterns);
        Map<Integer, Integer> step = new HashMap<>();
        Map<Integer, Amount> stepLeft = new HashMap<>();
        contracts.forEach((key, c) -> {
            step.put(key, 0);
            stepLeft.put(key, c.batches()[0]);
        });
        List<Coming> flying = new ArrayList<>();
        while (true) {
            List<Integer> can = new ArrayList<>();
            Map<Integer, Amount> most = new HashMap<>();
            for (int id : patterns) {
                Amount rest = left.get(id);
                if (rest.signum() <= 0)
                    continue;
                Pattern pat = s.pattern(id);
                Amount n = rest;
                for (int slot = 0; slot < pat.inputCount(); slot++) {
                    Amount have = inv.getOrDefault(pat.inputItem(slot), Amount.ZERO);
                    if (pat.inputKind(slot) == InputKind.CONSUME)
                        n = n.min(have.div(pat.inputAmount(slot)));
                    else if (have.compareTo(pat.inputAmount(slot)) < 0)
                        n = Amount.ZERO;
                }
                n = gates.cap(contracts, step, stepLeft, id, n);
                if (n.signum() > 0) {
                    can.add(id);
                    most.put(id, n);
                }
            }
            if (can.isEmpty() && flying.isEmpty())
                return left.values().stream().allMatch(a -> a.signum() == 0) ? null : "left " + left + " holding " + inv;
            if (!flying.isEmpty() && (can.isEmpty() || r.nextBoolean())) {
                Coming c = flying.remove(r.nextInt(flying.size()));
                inv.merge(c.item(), c.amount(), Amount::add);
                continue;
            }
            int id = can.get(r.nextInt(can.size()));
            Amount max = most.get(id);
            Amount n = r.nextBoolean() ? max : Amount.of(1 + r.nextInt((int) Math.min(max.longValue(), 1000)));
            Pattern pat = s.pattern(id);
            for (int slot = 0; slot < pat.inputCount(); slot++)
                if (pat.inputKind(slot) == InputKind.CONSUME)
                    inv.merge(pat.inputItem(slot), Amount.ZERO.sub(pat.inputAmount(slot).mul(n)), Amount::add);
            for (int o = 0; o < pat.outputCount(); o++)
                flying.add(new Coming(pat.outputItem(o), pat.outputAmount(o).mul(n)));
            left.put(id, left.get(id).sub(n));
            gates.advance(contracts, step, stepLeft, id, n);
        }
    }
}
