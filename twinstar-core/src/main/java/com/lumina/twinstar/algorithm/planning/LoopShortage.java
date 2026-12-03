package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * What a loop with no order lacks: borrow, then give back.
 * <ol>
 * <li>what the totals alone are short of is lacking in any case;</li>
 * <li>lend, first all the stock still has and then, pattern by pattern, what the next one is short of to start, until
 * an order exists;</li>
 * <li>give back: do without each lent item (halves of the list first, then each amount), keeping only what an order
 * cannot be found without. What was lent beyond the stock goes first, so the stock is used before anything is
 * reported.</li>
 * </ol>
 * Every answer comes with the order that was found for it. When time runs out the rest stays lent: the list is longer
 * then, never wrong.
 */
final class LoopShortage {
    /** per place: extra to take from stock, and extra nobody has; {@code steps} runs everything with both added */
    record Answer(Amount[] fromStock, Amount[] lacking, @Nullable List<LoopSearch.Step> steps) {
    }

    private final LoopSearch search;
    private final Amount[] runs;
    private final Deadline dl;
    private final long tries;               // branches one trial may take
    private @Nullable List<LoopSearch.Step> steps;

    private LoopShortage(LoopSearch search, Amount[] runs, Deadline dl) {
        this.search = search;
        this.runs = runs;
        this.dl = dl;
        this.tries = 2000 + 20L * search.n;
    }

    /** {@code start}: what the job holds; {@code stock}: what it could still take. */
    static Answer find(LoopSearch search, Amount[] runs, Amount[] start, Amount[] stock, Deadline dl) {
        return new LoopShortage(search, runs, dl).find(start, stock);
    }

    private Answer find(Amount[] start, Amount[] stock) {
        int size = start.length;
        Amount[] all = everything();
        Amount[] short0 = totalsShort(start);
        Amount[] fromStock = zeros(size);
        Amount[] lacking = zeros(size);
        for (int i = 0; i < size; i++) {
            fromStock[i] = stock[i].min(short0[i]);
            lacking[i] = short0[i].sub(fromStock[i]);
        }
        Amount[] base = sum(start, fromStock, lacking);
        // what else could be lent: first from the stock
        Amount[] spare = zeros(size);
        for (int i = 0; i < size; i++)
            spare[i] = stock[i].sub(fromStock[i]).min(all[i]).clampNonNegative();
        Amount[] lent = zeros(size);
        if (!works(sum(base, spare))) {
            lent = borrow(sum(base, spare));
            if (!works(sum(base, spare, lent))) {
                // with everything each pattern will ever use at hand, any order works
                for (int i = 0; i < size; i++)
                    lent[i] = all[i].sub(base[i]).sub(spare[i]).clampNonNegative();
                works(sum(base, spare, lent));
            }
        }
        giveBack(lent, sum(base, spare));
        giveBack(spare, sum(base, lent));
        for (int i = 0; i < size; i++) {
            fromStock[i] = fromStock[i].add(spare[i]);
            lacking[i] = lacking[i].add(lent[i]);
        }
        return new Answer(fromStock, lacking, steps);
    }

    /** An order exists from {@code from}; it is kept. */
    private boolean works(Amount[] from) {
        List<LoopSearch.Step> found = search.find(runs.clone(), from, dl, tries);
        if (found != null)
            steps = found;
        return found != null;
    }

    /** Takes out of {@code lent} (in place) whatever an order can be found without, on top of {@code rest}. */
    private void giveBack(Amount[] lent, Amount[] rest) {
        List<Integer> names = names(lent);
        // whole items: halves of the list at once, then smaller pieces, then one by one
        for (int size = Math.max(1, names.size() / 2); !names.isEmpty() && !dl.softPassed(); size /= 2) {
            for (int at = 0; at < names.size() && !dl.softPassed(); at += size) {
                Amount[] trial = lent.clone();
                for (int c = at; c < Math.min(at + size, names.size()); c++)
                    trial[names.get(c)] = Amount.ZERO;
                if (works(sum(rest, trial)))
                    System.arraycopy(trial, 0, lent, 0, lent.length);
            }
            names = names(lent);
            if (size <= 1)
                break;
        }
        // then how much of each
        for (int i : names(lent)) {
            Amount low = Amount.ONE, high = lent[i];
            while (low.compareTo(high) < 0 && !dl.softPassed()) {
                Amount mid = low.add(high).div(Amount.of(2));
                Amount[] trial = lent.clone();
                trial[i] = mid;
                if (works(sum(rest, trial)))
                    high = mid;
                else
                    low = mid.add(Amount.ONE);
            }
            lent[i] = high;
        }
    }

    private static List<Integer> names(Amount[] a) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < a.length; i++)
            if (a[i].signum() > 0)
                out.add(i);
        return out;
    }

    private Amount[] totalsShort(Amount[] start) {
        Amount[] end = start.clone();
        for (int j = 0; j < search.n; j++)
            for (int t = 0; t < search.item[j].length; t++) {
                int i = search.item[j][t];
                end[i] = end[i].add(search.gives[j][t].mul(runs[j])).sub(search.used(j, t, runs[j]));
            }
        for (int i = 0; i < end.length; i++)
            end[i] = Amount.ZERO.sub(end[i]).clampNonNegative();
        return end;
    }

    /** All of each item the runs use up, and what has to be there besides. */
    private Amount[] everything() {
        int size = search.size;
        Amount[] used = zeros(size), held = zeros(size);
        for (int j = 0; j < search.n; j++)
            for (int t = 0; t < search.item[j].length; t++) {
                int i = search.item[j][t];
                used[i] = used[i].add(search.used(j, t, runs[j]));
                held[i] = held[i].max(search.holds[j][t]);
            }
        return sum(used, held);
    }

    /**
     * Pretending nothing is used up, starts every pattern it can from {@code from}; when stuck, lends the pattern that
     * misses the fewest items what it still lacks for all its runs. Nothing is simulated.
     */
    private Amount[] borrow(Amount[] from) {
        Amount[] could = from.clone();
        Amount[] lent = zeros(from.length);
        boolean[] started = new boolean[search.n];
        while (true) {
            for (boolean moved = true; moved; ) {
                moved = false;
                for (int j = 0; j < search.n; j++) {
                    if (started[j] || runs[j].signum() <= 0 || lacks(j, could) > 0)
                        continue;
                    started[j] = moved = true;
                    for (int t = 0; t < search.item[j].length; t++) {
                        int i = search.item[j][t];
                        could[i] = could[i].add(search.gives[j][t].mul(runs[j]));
                    }
                }
            }
            int pick = -1, fewest = Integer.MAX_VALUE;
            for (int j = 0; j < search.n; j++) {
                if (started[j] || runs[j].signum() <= 0)
                    continue;
                int m = lacks(j, could);
                if (m < fewest) {
                    fewest = m;
                    pick = j;
                }
            }
            if (pick < 0)
                return lent;
            for (int t = 0; t < search.item[pick].length; t++) {
                int i = search.item[pick][t];
                if (could[i].compareTo(first(pick, t)) >= 0)
                    continue;
                Amount need = need(pick, t).sub(could[i]);
                lent[i] = lent[i].add(need);
                could[i] = could[i].add(need);
            }
        }
    }

    /** What has to be there for one run. */
    private Amount first(int j, int t) {
        return (search.lasts[j][t] > 0 ? Amount.ONE : search.eats[j][t]).max(search.holds[j][t]);
    }

    /** What all runs of j take by themselves: one run's worth, and what every further run loses. */
    private Amount need(int j, int t) {
        if (search.lasts[j][t] > 0)
            return search.used(j, t, runs[j]).max(search.holds[j][t]);
        Amount in = search.eats[j][t];
        Amount loss = in.sub(search.gives[j][t]).clampNonNegative().mul(runs[j].sub(Amount.ONE));
        return in.add(loss).max(search.holds[j][t]);
    }

    private int lacks(int j, Amount[] could) {
        int m = 0;
        for (int t = 0; t < search.item[j].length; t++)
            if (could[search.item[j][t]].compareTo(first(j, t)) < 0)
                m++;
        return m;
    }

    private static Amount[] zeros(int size) {
        return LoopSearch.zeros(size);
    }

    private static Amount[] sum(Amount[]... parts) {
        Amount[] out = parts[0].clone();
        for (int p = 1; p < parts.length; p++)
            for (int i = 0; i < out.length; i++)
                out[i] = out[i].add(parts[p][i]);
        return out;
    }
}
