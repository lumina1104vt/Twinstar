package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.InputKind;
import com.lumina.twinstar.algorithm.model.Pattern;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.IntUnaryOperator;

/**
 * The order the patterns of a loop run in, for run counts already known: a depth-first search walked backwards from
 * the finished state (a run is taken back when its products are there), read the other way round an order that never
 * lacks anything. The same search for a loop of two items and of hundreds.
 * <p>
 * Pruned three ways, none of which loses an answer:
 * <ul>
 * <li>no choice: a run that takes nothing any other unfinished pattern needs (or gives back at least as much) is
 * taken at once;</li>
 * <li>give up early: even if nothing were used up, some pattern could never be reached;</li>
 * <li>a state already searched and failed is not searched again.</li>
 * </ul>
 * A search that wanders starts again with the choices shuffled (a fixed seed: the same order gives the same answer),
 * more branches allowed each time, the failed states kept.
 * <p>
 * Works on the items {@code index} gives a place to (the loop's members); the others are taken to be there.
 */
final class LoopSearch {
    /** {@code batch} runs of pattern {@code j} (its place in the list given), one after another. */
    record Step(int j, Amount batch) {
    }

    /** Branch points past which a search without a deadline gives up. */
    private static final long MAX_BRANCHES = 2_000_000;

    final int size;
    final int n;
    final int[][] item;             // per pattern: the places it touches
    final Amount[][] eats;          // used up per run (a tool: see lasts)
    final Amount[][] gives;         // made per run
    final Amount[][] holds;         // must be there, is not used up
    final int[][] lasts;            // tool durability, 0 = plain
    private final int[][] takenFrom;        // per place: patterns whose taking back needs it (they make or hold it)

    LoopSearch(Snapshot snap, int[] patterns, IntUnaryOperator index, int size) {
        this.size = size;
        n = patterns.length;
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
                if (i >= 0) {
                    int t = at.indexOf(i);
                    gives[j][t] = gives[j][t].add(p.outputAmount(o));
                }
            }
        }
        List<List<Integer>> by = new ArrayList<>(size);
        for (int i = 0; i < size; i++)
            by.add(new ArrayList<>(2));
        for (int j = 0; j < n; j++)
            for (int t = 0; t < item[j].length; t++)
                if (gives[j][t].signum() > 0 || holds[j][t].signum() > 0)
                    by.get(item[j][t]).add(j);
        takenFrom = new int[size][];
        for (int i = 0; i < size; i++)
            takenFrom[i] = by.get(i).stream().mapToInt(Integer::intValue).toArray();
    }

    private static void add(List<Integer> at, int i) {
        if (i >= 0 && !at.contains(i))
            at.add(i);
    }

    static Amount[] zeros(int m) {
        Amount[] a = new Amount[m];
        Arrays.fill(a, Amount.ZERO);
        return a;
    }

    Amount used(int j, int t, Amount runs) {
        return lasts[j][t] > 0 ? runs.ceilDiv(lasts[j][t]) : eats[j][t].mul(runs);
    }

    /**
     * An order that runs everything in {@code runs} from at most {@code start}, in forward order; null when there is
     * none, or none was found before {@code dl}.
     */
    @Nullable List<Step> find(Amount[] runs, Amount[] start, Deadline dl) {
        return find(runs, start, dl, MAX_BRANCHES);
    }

    /** As above, giving up after {@code maxBranches} branch points. */
    @Nullable List<Step> find(Amount[] runs, Amount[] start, Deadline dl, long maxBranches) {
        if (!allCanStart(runs, start))
            return null;
        Amount[] end = start.clone();
        for (int j = 0; j < n; j++)
            for (int t = 0; t < item[j].length; t++)
                end[item[j][t]] = end[item[j][t]].add(gives[j][t].mul(runs[j])).sub(used(j, t, runs[j]));
        for (Amount a : end)
            if (a.signum() < 0)
                return null;
        Set<Long> dead = new HashSet<>();
        long branchLimit = Math.max(100, 2L * n);
        long spent = 0;
        for (int seed = 0; ; seed++) {
            Walk w = new Walk(runs, end, dead, seed == 0 ? null : new Random(seed), branchLimit, dl);
            Boolean found = w.run();
            if (Boolean.TRUE.equals(found)) {
                List<Step> steps = new ArrayList<>(w.logged);
                for (int at = w.logged - 1; at >= 0; at--)
                    steps.add(new Step(w.logJ[at], w.logN[at]));
                // a tool worn batch by batch can take more than the totals said: read forwards it must hold
                return runsFrom(steps, start) ? steps : null;
            }
            spent += w.branches;
            if (found != null || dl.softPassed() || spent > maxBranches)
                return null;
            branchLimit += branchLimit * 3 / 10;
        }
    }

    /** Even if nothing were used up, can every pattern still to run ever start from {@code start}? */
    private boolean allCanStart(Amount[] runs, Amount[] start) {
        return closure(runs, start, false);
    }

    /**
     * Pretending nothing is used up, whether every pattern with runs left is reached. Forwards a run needs what it
     * eats or holds and adds what it gives; {@code backwards} it needs what it gives and holds and adds what it ate.
     */
    private boolean closure(Amount[] left, Amount[] inv, boolean backwards) {
        Amount[] could = inv.clone();
        boolean[] done = new boolean[n];
        int open = 0;
        for (int j = 0; j < n; j++)
            if (left[j].signum() > 0)
                open++;
        boolean moved = true;
        while (open > 0 && moved) {
            moved = false;
            for (int j = 0; j < n; j++) {
                if (done[j] || left[j].signum() <= 0)
                    continue;
                boolean ready = true;
                for (int t = 0; t < item[j].length && ready; t++) {
                    Amount one = backwards ? gives[j][t].add(holds[j][t])
                            : (lasts[j][t] > 0 ? Amount.ONE : eats[j][t]).max(holds[j][t]);
                    ready = could[item[j][t]].compareTo(one) >= 0;
                }
                if (!ready)
                    continue;
                done[j] = true;
                open--;
                moved = true;
                for (int t = 0; t < item[j].length; t++) {
                    Amount more = backwards ? used(j, t, left[j]) : gives[j][t].mul(left[j]);
                    could[item[j][t]] = could[item[j][t]].add(more);
                }
            }
        }
        return open == 0;
    }

    /** The steps, run in order from {@code start}, never lack anything. */
    private boolean runsFrom(List<Step> steps, Amount[] start) {
        Amount[] inv = start.clone();
        for (Step step : steps) {
            int j = step.j();
            Amount b = step.batch();
            for (int t = 0; t < item[j].length; t++) {
                int i = item[j][t];
                Amount in = lasts[j][t] > 0 ? Amount.ZERO : eats[j][t];
                Amount first = lasts[j][t] > 0 ? used(j, t, b) : in;
                Amount loss = in.compareTo(gives[j][t]) > 0 ? in.sub(gives[j][t]).mul(b.sub(Amount.ONE)) : Amount.ZERO;
                if (inv[i].compareTo(first.add(loss).max(holds[j][t])) < 0)
                    return false;
                inv[i] = inv[i].add(gives[j][t].mul(b)).sub(used(j, t, b));
            }
        }
        return true;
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

    private static final class Frame {
        int depth;
        long hash;
        int[] j;
        Amount[] batch;
        int next, count;
    }

    /** One search, from the finished state back. */
    private final class Walk {
        private final Amount[] left, inv;
        private final int[] alive;          // per place: unfinished patterns whose taking back needs it
        private final Set<Long> dead;
        private final @Nullable Random shuffle;
        private final long branchLimit;
        private final Deadline dl;
        private final int[] ring = new int[n + 1];
        private final boolean[] queued = new boolean[n];
        private int head, waiting, todo;
        private long hash;
        int[] logJ = new int[64];
        Amount[] logN = new Amount[64];
        int logged;
        long branches;

        Walk(Amount[] runs, Amount[] end, Set<Long> dead, @Nullable Random shuffle, long branchLimit, Deadline dl) {
            this.dead = dead;
            this.shuffle = shuffle;
            this.branchLimit = branchLimit;
            this.dl = dl;
            left = runs.clone();
            inv = end.clone();
            alive = new int[size];
            for (int j = 0; j < n; j++) {
                if (left[j].signum() <= 0)
                    continue;
                todo++;
                count(j, 1);
                hash ^= mix(j, left[j]);
            }
        }

        private void count(int j, int by) {
            for (int t = 0; t < item[j].length; t++)
                if (gives[j][t].signum() > 0 || holds[j][t].signum() > 0)
                    alive[item[j][t]] += by;
        }

        private long mix(int j, Amount a) {
            long v = (j + 1) * 0x9E3779B97F4A7C15L + a.hashCode() * 0xC2B2AE3D27D4EB4FL;
            v ^= v >>> 31;
            v *= 0xBF58476D1CE4E5B9L;
            return v ^ (v >>> 29);
        }

        private void push(int j) {
            if (!queued[j]) {
                queued[j] = true;
                ring[(head + waiting++) % ring.length] = j;
            }
        }

        /** How many runs of j can be taken back at once. */
        private Amount most(int j) {
            Amount batch = left[j];
            for (int t = 0; t < item[j].length; t++) {
                Amount made = gives[j][t];
                // taking a run back removes its products; what is left must still show what has to be there before it
                Amount spare = inv[item[j][t]].sub(holds[j][t]);
                if (spare.compareTo(made) < 0)
                    return Amount.ZERO;
                Amount back = lasts[j][t] > 0 ? Amount.ZERO : eats[j][t];
                if (made.compareTo(back) > 0)
                    batch = batch.min(spare.sub(made).div(made.sub(back)).add(Amount.ONE));
            }
            return batch;
        }

        private void fire(int j, Amount batch) {
            if (logged == logJ.length) {
                logJ = Arrays.copyOf(logJ, logged * 2);
                logN = Arrays.copyOf(logN, logged * 2);
            }
            logJ[logged] = j;
            logN[logged++] = batch;
            for (int t = 0; t < item[j].length; t++) {
                int i = item[j][t];
                Amount before = inv[i];
                inv[i] = before.sub(gives[j][t].mul(batch)).add(used(j, t, batch));
                if (inv[i].compareTo(before) > 0)
                    for (int k : takenFrom[i])
                        push(k);            // what grew may let others be taken back
            }
            hash ^= mix(j, left[j]);
            left[j] = left[j].sub(batch);
            hash ^= mix(j, left[j]);
            if (left[j].signum() == 0) {
                todo--;
                count(j, -1);
                for (int t = 0; t < item[j].length; t++)
                    if (alive[item[j][t]] == 1)
                        for (int k : takenFrom[item[j][t]])
                            push(k);
            }
        }

        private void undo(int depth) {
            while (logged > depth) {
                int j = logJ[--logged];
                Amount batch = logN[logged];
                if (left[j].signum() == 0) {
                    todo++;
                    count(j, 1);
                }
                hash ^= mix(j, left[j]);
                left[j] = left[j].add(batch);
                hash ^= mix(j, left[j]);
                for (int t = 0; t < item[j].length; t++) {
                    int i = item[j][t];
                    inv[i] = inv[i].add(gives[j][t].mul(batch)).sub(used(j, t, batch));
                }
            }
            while (waiting > 0) {
                queued[ring[head]] = false;
                head = (head + 1) % ring.length;
                waiting--;
            }
        }

        /** Taking j back hurts nobody: nothing it removes is needed by another, or it comes back at least as much. */
        private boolean harmless(int j) {
            for (int t = 0; t < item[j].length; t++) {
                if (gives[j][t].signum() <= 0 || alive[item[j][t]] <= 1)
                    continue;
                if (lasts[j][t] > 0 || eats[j][t].compareTo(gives[j][t]) < 0)
                    return false;
            }
            return true;
        }

        /** Takes back everything that needs no choice, first come first served so batches grow. */
        private void settle() {
            while (waiting > 0) {
                int j = ring[head];
                head = (head + 1) % ring.length;
                waiting--;
                queued[j] = false;
                if (left[j].signum() > 0 && harmless(j)) {
                    Amount batch = most(j);
                    if (batch.signum() > 0)
                        fire(j, batch);
                }
            }
        }

        private Frame frame() {
            Frame f = new Frame();
            f.depth = logged;
            f.hash = hash;
            int found = 0;
            int[] ready = new int[n];
            Amount[] most = new Amount[n];
            long[] key = new long[n];
            for (int j = 0; j < n; j++) {
                if (left[j].signum() <= 0)
                    continue;
                Amount b = most(j);
                if (b.signum() <= 0)
                    continue;
                // first what takes least from what others need, then what feeds most of them
                int takes = 0, feeds = 0;
                for (int t = 0; t < item[j].length; t++) {
                    int i = item[j][t];
                    if (gives[j][t].signum() > 0 && alive[i] > 1 && eats[j][t].compareTo(gives[j][t]) < 0)
                        takes++;
                    if (alive[i] > 0 && eats[j][t].compareTo(gives[j][t]) > 0)
                        feeds++;
                }
                ready[found] = j;
                most[found] = b;
                key[found] = ((long) takes << 42) + ((long) ((1 << 20) - Math.min(feeds, 1 << 20)) << 21) + found;
                found++;
            }
            long[] sorted = Arrays.copyOf(key, found);
            Arrays.sort(sorted);
            int[] order = new int[found];
            for (int c = 0; c < found; c++)
                order[c] = (int) (sorted[c] & ((1 << 21) - 1));
            if (shuffle != null)
                for (int c = found - 1; c > 0; c--) {
                    int d = shuffle.nextInt(c + 1);
                    int x = order[c];
                    order[c] = order[d];
                    order[d] = x;
                }
            f.j = new int[found * 3];
            f.batch = new Amount[found * 3];
            for (int c : order) {
                f.j[f.count] = ready[c];
                f.batch[f.count++] = most[c];
            }
            // smaller bites, after every whole batch: half, then a single run
            for (int c : order) {
                Amount b = most[c];
                if (b.compareTo(Amount.ONE) <= 0)
                    continue;
                if (b.compareTo(Amount.of(3)) > 0) {
                    f.j[f.count] = ready[c];
                    f.batch[f.count++] = b.div(Amount.of(2));
                }
                f.j[f.count] = ready[c];
                f.batch[f.count++] = Amount.ONE;
            }
            return f;
        }

        /** TRUE found; FALSE there is none; null out of branches or time. */
        @Nullable Boolean run() {
            for (int j = 0; j < n; j++)
                if (left[j].signum() > 0)
                    push(j);
            settle();
            if (todo == 0)
                return true;
            if (!closure(left, inv, true))
                return false;
            List<Frame> stack = new ArrayList<>();
            stack.add(frame());
            branches = 1;
            while (!stack.isEmpty()) {
                Frame f = stack.get(stack.size() - 1);
                if (f.next == f.count) {
                    dead.add(f.hash);
                    stack.remove(stack.size() - 1);
                    if (!stack.isEmpty())
                        undo(stack.get(stack.size() - 1).depth);
                    continue;
                }
                if (branches > branchLimit || dl.softPassed())
                    return null;
                int j = f.j[f.next];
                Amount b = f.batch[f.next++];
                fire(j, b);
                settle();
                if (todo == 0)
                    return true;
                if (dead.contains(hash)) {
                    undo(f.depth);
                    continue;
                }
                if (!closure(left, inv, true)) {
                    dead.add(hash);
                    undo(f.depth);
                    continue;
                }
                branches++;
                stack.add(frame());
            }
            return false;
        }
    }
}
