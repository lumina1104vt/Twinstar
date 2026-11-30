package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.InputKind;
import com.lumina.twinstar.algorithm.model.Pattern;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * A firing order found from its end. "Run what can run" from the start spends the last unit of
 * something on a pattern that does not give it back, and stops. Walked backwards, from what is there
 * once everything has run, a run is taken back whenever its products are there; the order read the
 * other way round is one that never lacks anything.
 * <p>
 * Works on the items {@code index} gives a place to (a loop's members, or everything a plan
 * touches); the others are taken to be there.
 */
final class BackwardSchedule {
    /** Steps past which there is no order worth following. */
    static final int MAX_STEPS = 200_000;
    private static final int MAX_SWEEPS = 50_000;

    /** {@code batch} runs of pattern {@code j} (its place in the list given), one after another. */
    record Step(int j, Amount batch) {
    }

    private final int size;
    private final int[][] item;             // per pattern: the places it touches
    private final Amount[][] eats;          // used up per run (a tool: one for every `lasts` runs)
    private final Amount[][] gives;         // made per run
    private final Amount[][] holds;         // must be there, is not used up
    private final int[][] lasts;            // tool durability, 0 = plain

    BackwardSchedule(Snapshot snap, int[] patterns, IntUnaryOperator index, int size) {
        this.size = size;
        int n = patterns.length;
        item = new int[n][];
        eats = new Amount[n][];
        gives = new Amount[n][];
        holds = new Amount[n][];
        lasts = new int[n][];
        for (int j = 0; j < n; j++) {
            Pattern p = snap.pattern(patterns[j]);
            List<Integer> at = new ArrayList<>();
            for (int slot = 0; slot < p.inputCount(); slot++)
                add(at, index.applyAsInt(p.inputItem(slot)));
            for (int o = 0; o < p.outputCount(); o++)
                add(at, index.applyAsInt(p.outputItem(o)));
            int m = at.size();
            item[j] = new int[m];
            eats[j] = zeros(m);
            gives[j] = zeros(m);
            holds[j] = zeros(m);
            lasts[j] = new int[m];
            for (int t = 0; t < m; t++)
                item[j][t] = at.get(t);
            for (int slot = 0; slot < p.inputCount(); slot++) {
                int i = index.applyAsInt(p.inputItem(slot));
                if (i < 0)
                    continue;
                int t = at.indexOf(i);
                InputKind kind = p.inputKind(slot);
                if (kind == InputKind.CONSUME || (kind == InputKind.TOOL && p.inputDurability(slot) <= 0)) {
                    eats[j][t] = eats[j][t].add(p.inputAmount(slot));
                } else if (kind == InputKind.TOOL) {
                    eats[j][t] = eats[j][t].add(Amount.ONE);
                    lasts[j][t] = p.inputDurability(slot);
                } else {
                    holds[j][t] = holds[j][t].max(p.inputAmount(slot));
                }
            }
            for (int o = 0; o < p.outputCount(); o++) {
                int i = index.applyAsInt(p.outputItem(o));
                if (i >= 0)
                    gives[j][at.indexOf(i)] = p.sureOutputAmount(o);
            }
        }
    }

    private static void add(List<Integer> at, int i) {
        if (i >= 0 && !at.contains(i))
            at.add(i);
    }

    static Amount[] zeros(int n) {
        Amount[] a = new Amount[n];
        java.util.Arrays.fill(a, Amount.ZERO);
        return a;
    }

    private Amount used(int j, int t, Amount runs) {
        return lasts[j][t] > 0 ? runs.ceilDiv(lasts[j][t]) : eats[j][t].mul(runs);
    }

    /**
     * An order that runs everything in {@code runs} and ends with at most {@code start} plus what the
     * runs make net, or null. Its {@link #needed} amounts are what must be there to begin with.
     */
    @Nullable List<Step> find(Amount[] runs, Amount[] start, Deadline dl) {
        int n = item.length;
        Amount[] inv = start.clone();
        for (int j = 0; j < n; j++)
            for (int t = 0; t < item[j].length; t++) {
                int i = item[j][t];
                inv[i] = inv[i].add(gives[j][t].mul(runs[j])).sub(used(j, t, runs[j]));
            }
        for (Amount a : inv)
            if (a.signum() < 0)
                return null;
        Amount[] left = runs.clone();
        List<Step> back = new ArrayList<>();
        for (int sweep = 0; sweep < MAX_SWEEPS; sweep++) {
            dl.checkHard();
            boolean done = true;
            boolean moved = false;
            for (int j = 0; j < n; j++) {
                if (left[j].signum() <= 0)
                    continue;
                done = false;
                Amount batch = takeBack(j, inv, left[j]);
                if (batch.signum() <= 0)
                    continue;
                for (int t = 0; t < item[j].length; t++) {
                    int i = item[j][t];
                    inv[i] = inv[i].sub(gives[j][t].mul(batch)).add(used(j, t, batch));
                }
                left[j] = left[j].sub(batch);
                moved = true;
                back.add(new Step(j, batch));
                if (back.size() > MAX_STEPS)
                    return null;
            }
            if (done) {
                Collections.reverse(back);
                return back;
            }
            if (!moved)
                return null;
        }
        return null;
    }

    /** How many runs of pattern {@code j} can be taken back: their products have to be there. */
    private Amount takeBack(int j, Amount[] inv, Amount most) {
        Amount batch = most;
        for (int t = 0; t < item[j].length; t++) {
            Amount made = gives[j][t];
            Amount hold = holds[j][t];
            Amount have = inv[item[j][t]];
            // taking a run back removes its products; what is left must still show what has to be there
            // before the run (a template given back was there already, not made by this run)
            Amount spare = have.sub(hold);
            if (spare.compareTo(made) < 0)
                return Amount.ZERO;
            Amount back = lasts[j][t] > 0 ? Amount.ZERO : eats[j][t];
            if (made.compareTo(back) > 0)
                batch = batch.min(spare.sub(made).div(made.sub(back)).add(Amount.ONE));
        }
        return batch;
    }

    /** What each item must be there before the first step for every step to find its materials. */
    Amount[] needed(List<Step> steps) {
        Amount[] need = zeros(size);
        Amount[] net = zeros(size);         // change since the start, may be negative
        for (Step step : steps) {
            int j = step.j();
            Amount n = step.batch();
            for (int t = 0; t < item[j].length; t++) {
                int i = item[j][t];
                // the last run of the batch needs the most: its inputs after the others took their loss
                Amount in = lasts[j][t] > 0 ? Amount.ZERO : eats[j][t];
                Amount first = lasts[j][t] > 0 ? used(j, t, n) : in;
                Amount loss = in.compareTo(gives[j][t]) > 0 ? in.sub(gives[j][t]).mul(n.sub(Amount.ONE)) : Amount.ZERO;
                Amount want = first.add(loss).max(holds[j][t]);
                Amount shortBy = want.sub(net[i]).sub(need[i]);
                if (shortBy.signum() > 0)
                    need[i] = need[i].add(shortBy);
                net[i] = net[i].add(gives[j][t].mul(n)).sub(used(j, t, n));
            }
        }
        return need;
    }
}
