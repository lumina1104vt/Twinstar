package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.TestGraphs;
import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.Overlay;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a loop without an order is said to lack. */
@Timeout(300)
class LoopShortageTest {

    /** 1 A → 4 B, 2 B → 1 A with nothing at hand: one A is all it takes */
    @Test
    void anUnstartedLoopLacksOneSeed() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(1, 1).output(2, 4));
        g.pattern(b -> b.input(2, 2).output(1, 1));
        Snapshot s = g.flush();
        LoopSearch search = new LoopSearch(s, new int[]{0, 1}, item -> item - 1, 2);
        Amount[] runs = {Amount.of(500), Amount.of(1000)};
        Amount[] none = {Amount.ZERO, Amount.ZERO};
        LoopShortage.Answer a = LoopShortage.find(search, runs, none, none, Deadline.NONE);
        assertEquals(1, Arrays.stream(a.lacking()).filter(x -> x.signum() > 0).count(), Arrays.toString(a.lacking()));
        assertEquals(Amount.ONE, a.lacking()[0].max(a.lacking()[1].div(Amount.of(2))));
        assertNotNull(a.steps());
    }

    /** the same loop with B in stock: taken from there, nothing is reported */
    @Test
    void theStockIsUsedBeforeAnythingIsReported() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(1, 1).output(2, 4));
        g.pattern(b -> b.input(2, 2).output(1, 1));
        Snapshot s = g.flush();
        LoopSearch search = new LoopSearch(s, new int[]{0, 1}, item -> item - 1, 2);
        Amount[] runs = {Amount.of(500), Amount.of(1000)};
        LoopShortage.Answer a = LoopShortage.find(search, runs, new Amount[]{Amount.ZERO, Amount.ZERO},
                new Amount[]{Amount.ZERO, Amount.of(64)}, Deadline.NONE);
        assertTrue(Arrays.stream(a.lacking()).allMatch(x -> x.signum() == 0), Arrays.toString(a.lacking()));
        assertEquals(Amount.of(2), a.fromStock()[1]);
    }

    /**
     * Random small loops without an order. With the list added there is one (and the order returned runs); no listed
     * item can be left out. Also counted: how often a list names more kinds than the fewest that would do.
     */
    @Test
    void theListIsEnoughAndNothingInItIsSpare() {
        Random r = new Random(11);
        int cases = 0, longer = 0;
        for (int round = 0; round < 200_000 && cases < 1500; round++) {
            int k = 2 + r.nextInt(4);
            TestGraphs g = new TestGraphs();
            long[][] in = new long[k][k], out = new long[k][k];
            for (int j = 0; j < k; j++) {
                int self = j;
                in[j][(j + k - 1) % k] += 1 + r.nextInt(3);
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
            int[] ids = new int[k];
            Amount[] runs = new Amount[k], start = new Amount[k], stock = new Amount[k];
            for (int j = 0; j < k; j++) {
                ids[j] = j;
                runs[j] = Amount.of(1 + r.nextInt(4));
                start[j] = Amount.of(r.nextInt(3) == 0 ? 1 + r.nextInt(3) : 0);
                stock[j] = Amount.ZERO;
            }
            LoopSearch search = new LoopSearch(s, ids, item -> item - 1, k);
            if (search.find(runs.clone(), start, Deadline.NONE) != null)
                continue;
            cases++;
            LoopShortage.Answer a = LoopShortage.find(search, runs, start, stock, Deadline.NONE);
            Amount[] with = start.clone();
            int kinds = 0;
            for (int i = 0; i < k; i++) {
                with[i] = with[i].add(a.lacking()[i]);
                if (a.lacking()[i].signum() > 0)
                    kinds++;
            }
            String what = "recipes " + Arrays.deepToString(in) + " -> " + Arrays.deepToString(out) + " runs "
                    + Arrays.toString(runs) + " start " + Arrays.toString(start) + " list " + Arrays.toString(a.lacking());
            assertNotNull(a.steps(), what);
            assertNotNull(search.find(runs.clone(), with, Deadline.NONE), what);
            for (int i = 0; i < k; i++) {
                if (a.lacking()[i].signum() == 0)
                    continue;
                Amount[] less = with.clone();
                less[i] = start[i];
                assertEquals(null, search.find(runs.clone(), less, Deadline.NONE), "spare item " + i + ": " + what);
            }
            if (kinds > fewestKinds(search, runs, start))
                longer++;
        }
        System.out.println("lists " + cases + ", naming more kinds than needed " + longer);
        assertTrue(cases >= 1000, "too few loops without an order: " + cases);
        assertTrue(longer * 10 < cases, "too many long lists: " + longer + " of " + cases);
    }

    private static int fewestKinds(LoopSearch search, Amount[] runs, Amount[] start) {
        int k = start.length;
        int fewest = k;
        for (int set = 0; set < 1 << k; set++) {
            if (Integer.bitCount(set) >= fewest)
                continue;
            Amount[] with = start.clone();
            for (int i = 0; i < k; i++)
                if ((set >> i & 1) != 0)
                    with[i] = with[i].add(Amount.of(1000));
            if (search.find(runs.clone(), with, Deadline.NONE) != null)
                fewest = Integer.bitCount(set);
        }
        return fewest;
    }

    /** whole plans: a plan that lacks something can be made once the listed items are in stock */
    @Test
    void aPlanBecomesCompleteWithItsListInStock() {
        Random r = new Random(5);
        int lacking = 0, still = 0;
        for (int round = 0; round < 20_000 && lacking < 500; round++) {
            int n = 2 + r.nextInt(4);
            int[][] recipe = new int[n][];
            for (int i = 0; i < n; i++)
                recipe[i] = new int[]{1 + r.nextInt(2), i == 0 ? 3 + r.nextInt(3) : 1 + r.nextInt(2), r.nextBoolean() ? 1 : 0};
            Map<Integer, Long> stock = new HashMap<>();
            stock.put(10, 1_000_000L);
            if (r.nextBoolean())
                stock.put(1 + r.nextInt(n), (long) (1 + r.nextInt(2)));
            int amount = 1 + r.nextInt(30);
            Plan p = plan(recipe, stock, amount);
            if (p.isComplete())
                continue;
            lacking++;
            p.missing.forEach((item, a) -> stock.merge(item, a.longValue(), Long::sum));
            Plan again = plan(recipe, stock, amount);
            if (!again.isComplete())
                still++;
        }
        System.out.println("lacking plans " + lacking + ", still lacking with the list in stock " + still);
        assertTrue(lacking >= 200, "too few lacking plans: " + lacking);
        assertEquals(0, still);
    }

    /** a loop of items 1…n fed with raw material 10, item 9 made from the first */
    private static Plan plan(int[][] recipe, Map<Integer, Long> stock, int amount) {
        TestGraphs g = new TestGraphs();
        int n = recipe.length;
        for (int i = 0; i < n; i++) {
            int item = i + 1, prev = i == 0 ? n : i;
            int[] q = recipe[i];
            g.pattern(b -> {
                b.input(prev, q[0]).output(item, q[1]);
                if (q[2] == 1)
                    b.input(10, 1);
            });
        }
        g.pattern(b -> b.input(1, 2).output(9, 1));
        stock.forEach(g::stock);
        Snapshot s = g.flush();
        return Planner.plan(s, g.stockSnapshot(), 9, Amount.of(amount), new Overlay(), Deadline.NONE);
    }
}
