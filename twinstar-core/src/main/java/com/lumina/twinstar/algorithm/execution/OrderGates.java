package com.lumina.twinstar.algorithm.execution;

import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.planning.CycleContract;
import com.lumina.twinstar.algorithm.planning.LoopGroups;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * When a job may start a pattern's runs. Two rules, nothing else:
 * <ul>
 * <li>a loop's patterns run in the loop's order ({@link CycleContract}), step after step;</li>
 * <li>a pattern that takes from a loop it is not part of waits until that loop's order is through, so it can never
 * take what the loop still needs.</li>
 * </ul>
 * Everything else runs whenever its materials are there. Which loop is in which step is the job's to keep (and save);
 * here is what follows from the plan alone.
 */
final class OrderGates {
    /** no order of its own */
    static final int NONE = Integer.MIN_VALUE;

    private final Map<Integer, Integer> orderOf = new HashMap<>();
    private final Map<Integer, int[]> waitsFor = new HashMap<>();

    OrderGates(Map<Integer, CycleContract> contracts, Snapshot snap, int[] patterns) {
        if (contracts.isEmpty())
            return;
        contracts.forEach((key, c) -> {
            for (int p : c.patterns())
                orderOf.put(p, key);
        });
        int[][] takers = LoopGroups.takers(snap, patterns);
        Map<Integer, List<Integer>> waits = new LinkedHashMap<>();
        for (int j = 0; j < patterns.length; j++) {
            int key = orderOf(patterns[j]);
            if (key == NONE)
                continue;
            for (int k : takers[j]) {
                if (orderOf(patterns[k]) == key)
                    continue;
                List<Integer> l = waits.computeIfAbsent(patterns[k], x -> new ArrayList<>(1));
                if (!l.contains(key))
                    l.add(key);
            }
        }
        waits.forEach((p, l) -> waitsFor.put(p, l.stream().mapToInt(Integer::intValue).toArray()));
    }

    /** The key of the order {@code pattern} is in, {@link #NONE} when it is in none. */
    int orderOf(int pattern) {
        return orderOf.getOrDefault(pattern, NONE);
    }

    /**
     * How many of {@code n} runs of {@code pattern} may start now. {@code step} and {@code left}: for every order still
     * running its step and the runs left of it.
     */
    Amount cap(Map<Integer, CycleContract> contracts, Map<Integer, Integer> step, Map<Integer, Amount> left, int pattern, Amount n) {
        int[] waits = waitsFor.get(pattern);
        if (waits != null)
            for (int key : waits)
                if (step.containsKey(key))
                    return Amount.ZERO;
        int key = orderOf(pattern);
        Integer at = key == NONE ? null : step.get(key);
        if (at == null)
            return n;
        return contracts.get(key).patterns()[at] == pattern ? n.min(left.get(key)) : Amount.ZERO;
    }

    /** What moved on after runs were started: nothing, the order's next step, or the end of the order. */
    enum Moved {
        NOTHING, NEXT_STEP, ORDER_DONE
    }

    Moved advance(Map<Integer, CycleContract> contracts, Map<Integer, Integer> step, Map<Integer, Amount> left, int pattern, Amount n) {
        int key = orderOf(pattern);
        if (key == NONE || !step.containsKey(key))
            return Moved.NOTHING;
        Amount rest = left.get(key).sub(n);
        if (rest.signum() > 0) {
            left.put(key, rest);
            return Moved.NOTHING;
        }
        CycleContract c = contracts.get(key);
        int next = step.get(key) + 1;
        if (next >= c.patterns().length) {
            step.remove(key);
            left.remove(key);
            return Moved.ORDER_DONE;
        }
        step.put(key, next);
        left.put(key, c.batches()[next]);
        return Moved.NEXT_STEP;
    }
}
