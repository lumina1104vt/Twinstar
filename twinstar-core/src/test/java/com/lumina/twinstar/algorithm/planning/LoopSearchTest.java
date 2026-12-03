package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.TestGraphs;
import com.lumina.twinstar.algorithm.cache.Scc;
import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The search for a loop's order against every order tried by hand, and the one way of counting a loop. */
@Timeout(300)
class LoopSearchTest {

    /** taking back greedily takes the first recipe first and leaves the second nothing: the search comes back */
    @Test
    void whatGreedyTakingBackMissesIsFound() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(2, 2).output(1, 2).output(2, 1));    // 2 B → 2 A + 1 B
        g.pattern(b -> b.input(1, 1).output(1, 1).output(2, 4));    // 1 A → 1 A + 4 B
        Snapshot s = g.flush();
        LoopSearch search = new LoopSearch(s, new int[]{0, 1}, item -> item == 1 ? 0 : item == 2 ? 1 : -1, 2);
        List<LoopSearch.Step> steps = search.find(new Amount[]{Amount.ONE, Amount.ONE},
                new Amount[]{Amount.ZERO, Amount.of(3)}, Deadline.NONE);
        assertNotNull(steps);
        assertEquals(0, steps.get(0).j());
    }

    @Test
    void aLoopWithNothingToStartFromHasNoOrder() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(1, 1).output(2, 4));
        g.pattern(b -> b.input(2, 2).output(1, 1));
        Snapshot s = g.flush();
        LoopSearch search = new LoopSearch(s, new int[]{0, 1}, item -> item - 1, 2);
        assertNull(search.find(new Amount[]{Amount.of(5), Amount.of(5)}, new Amount[]{Amount.ZERO, Amount.ZERO}, Deadline.NONE));
        assertNotNull(search.find(new Amount[]{Amount.of(5), Amount.of(5)}, new Amount[]{Amount.ONE, Amount.ZERO}, Deadline.NONE));
    }

    /** small random loops: an order is found exactly when trying every order finds one */
    @Test
    void agreesWithTryingEveryOrder() {
        Random r = new Random(7);
        int cases = 0, runnable = 0;
        while (cases < 6000) {
            int k = 2 + r.nextInt(5);
            TestGraphs g = new TestGraphs();
            long[][] in = new long[k][k], out = new long[k][k];
            for (int j = 0; j < k; j++) {
                int prev = (j + k - 1) % k, self = j;
                in[j][prev] += 1 + r.nextInt(3);
                if (r.nextInt(100) < 40)
                    in[j][r.nextInt(k)] += 1 + r.nextInt(2);
                out[j][self] += 1 + r.nextInt(4);
                if (r.nextInt(100) < 35)
                    out[j][r.nextInt(k)] += 1 + r.nextInt(2);
                g.pattern(b -> {
                    for (int i = 0; i < k; i++) {
                        if (in[self][i] > 0)
                            b.input(i + 1, in[self][i]);
                        if (out[self][i] > 0)
                            b.output(i + 1, out[self][i]);
                    }
                });
            }
            Snapshot s = g.flush();
            long[] runs = new long[k], start = new long[k];
            for (int j = 0; j < k; j++) {
                runs[j] = 1 + r.nextInt(5);
                start[j] = r.nextBoolean() ? 0 : 1 + r.nextInt(4);
            }
            boolean adds = true;
            for (int i = 0; i < k; i++) {
                long v = start[i];
                for (int j = 0; j < k; j++)
                    v += (out[j][i] - in[j][i]) * runs[j];
                adds &= v >= 0;
            }
            if (!adds)
                continue;
            cases++;
            int[] ids = new int[k];
            for (int j = 0; j < k; j++)
                ids[j] = j;
            boolean truth = exists(in, out, runs.clone(), start.clone(), new HashSet<>());
            List<LoopSearch.Step> steps = new LoopSearch(s, ids, item -> item - 1, k)
                    .find(amounts(runs), amounts(start), Deadline.NONE);
            assertEquals(truth, steps != null, () -> "recipes " + Arrays.deepToString(in) + " -> " + Arrays.deepToString(out)
                    + " runs " + Arrays.toString(runs) + " start " + Arrays.toString(start));
            if (steps == null)
                continue;
            runnable++;
            long[] have = start.clone(), left = runs.clone();
            for (LoopSearch.Step step : steps) {
                long n = step.batch().longValue();
                for (long x = 0; x < n; x++)
                    for (int i = 0; i < k; i++) {
                        have[i] -= in[step.j()][i];
                        assertTrue(have[i] >= 0, "the order lacks something");
                        // products come once the run has taken its materials
                        if (i == k - 1)
                            for (int o = 0; o < k; o++)
                                have[o] += out[step.j()][o];
                    }
                left[step.j()] -= n;
            }
            assertTrue(Arrays.stream(left).allMatch(v -> v == 0), "not every run is in the order");
        }
        assertTrue(runnable > 2000, "too few cases that can run: " + runnable);
    }

    /** a recipe's second product covers part of what another recipe was run for: those runs are taken back */
    @Test
    void countingTakesBackWhatASecondProductCovers() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(3, 1).output(1, 1));                     // C → A
        g.pattern(b -> b.input(3, 1).output(2, 1).output(1, 1));        // C → B + A
        g.pattern(b -> b.input(1, 1).input(2, 1).output(3, 4));         // A + B → 4 C
        Snapshot s = g.flush();
        Scc scc = s.sccAt(0);
        Amount[] demand = new Amount[scc.memberCount()];
        Arrays.fill(demand, Amount.ZERO);
        demand[scc.memberIndex(1)] = Amount.of(10);
        demand[scc.memberIndex(2)] = Amount.of(10);
        Amount[] runs = CycleSolver.runs(scc, demand);
        assertNotNull(runs);
        for (int i = 0; i < scc.memberCount(); i++) {
            long net = 0;
            for (int j = 0; j < scc.patternCount(); j++)
                net += scc.net(i, j).floor().longValue() * runs[j].longValue();
            assertTrue(net >= demand[i].longValue(), "member " + scc.member(i) + " is not covered");
        }
    }

    private static Amount[] amounts(long[] v) {
        return Arrays.stream(v).mapToObj(Amount::of).toArray(Amount[]::new);
    }

    private static boolean exists(long[][] in, long[][] out, long[] left, long[] have, Set<String> dead) {
        if (Arrays.stream(left).allMatch(v -> v == 0))
            return true;
        String key = Arrays.toString(left);
        if (dead.contains(key))
            return false;
        for (int j = 0; j < left.length; j++) {
            if (left[j] == 0)
                continue;
            boolean can = true;
            for (int i = 0; i < have.length; i++)
                can &= have[i] >= in[j][i];
            if (!can)
                continue;
            for (int i = 0; i < have.length; i++)
                have[i] += out[j][i] - in[j][i];
            left[j]--;
            boolean ok = exists(in, out, left, have, dead);
            left[j]++;
            for (int i = 0; i < have.length; i++)
                have[i] -= out[j][i] - in[j][i];
            if (ok)
                return true;
        }
        dead.add(key);
        return false;
    }
}
