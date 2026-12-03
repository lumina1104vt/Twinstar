package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.InputKind;
import com.lumina.twinstar.algorithm.model.Pattern;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which patterns of a job feed which, and the loops among them. The planner orders each loop on its own and the
 * executor holds back what takes from a loop until the loop has run; both read the same "feeds" from here, so
 * nothing ever waits in a circle.
 */
public final class LoopGroups {
    private LoopGroups() {
    }

    /** The items a pattern has that another may take once it has run: what it makes, and what it hands back. */
    private static Set<Integer> given(Pattern p) {
        Set<Integer> out = new LinkedHashSet<>();
        for (int o = 0; o < p.outputCount(); o++)
            out.add(p.outputItem(o));
        return out;
    }

    private static boolean uses(InputKind kind) {
        return kind == InputKind.CONSUME || kind == InputKind.TOOL;
    }

    /**
     * For every pattern of the list (by its place in it) the places of those that take from it: they use or need an item
     * it makes, or they use up one it only holds (they may not take it from under it).
     */
    public static int[][] takers(Snapshot snap, int[] patterns) {
        Map<Integer, List<Integer>> needs = new HashMap<>(), eats = new HashMap<>();
        for (int j = 0; j < patterns.length; j++) {
            Pattern p = snap.pattern(patterns[j]);
            for (int s = 0; s < p.inputCount(); s++) {
                boolean used = uses(p.inputKind(s));
                for (int a = -1; a < p.alternativeCount(s); a++) {
                    int item = a < 0 ? p.inputItem(s) : p.alternative(s, a);
                    needs.computeIfAbsent(item, k -> new ArrayList<>()).add(j);
                    if (used)
                        eats.computeIfAbsent(item, k -> new ArrayList<>()).add(j);
                }
            }
        }
        int[][] next = new int[patterns.length][];
        for (int j = 0; j < patterns.length; j++) {
            Pattern p = snap.pattern(patterns[j]);
            Set<Integer> to = new LinkedHashSet<>();
            for (int item : given(p))
                to.addAll(needs.getOrDefault(item, List.of()));
            for (int s = 0; s < p.inputCount(); s++)
                if (!uses(p.inputKind(s)))
                    for (int k : eats.getOrDefault(p.inputItem(s), List.of()))
                        if (k != j)
                            to.add(k);
            next[j] = to.stream().mapToInt(Integer::intValue).toArray();
        }
        return next;
    }

    /** One strongly connected group of patterns, as places in the list given; a loop needs an order of its own. */
    public record Group(int[] places, boolean loop) {
    }

    /** The groups, every group after all that feed it. */
    public static List<Group> of(Snapshot snap, int[] patterns) {
        int[][] next = takers(snap, patterns);
        int n = patterns.length;
        int[] index = new int[n], low = new int[n], at = new int[n], stack = new int[n], work = new int[n];
        boolean[] on = new boolean[n];
        java.util.Arrays.fill(index, -1);
        int counter = 0, top = 0;
        List<Group> found = new ArrayList<>();
        for (int root = 0; root < n; root++) {
            if (index[root] >= 0)
                continue;
            int depth = 0;
            work[depth++] = root;
            index[root] = low[root] = counter++;
            stack[top++] = root;
            on[root] = true;
            while (depth > 0) {
                int v = work[depth - 1];
                if (at[v] < next[v].length) {
                    int u = next[v][at[v]++];
                    if (index[u] < 0) {
                        index[u] = low[u] = counter++;
                        stack[top++] = u;
                        on[u] = true;
                        work[depth++] = u;
                    } else if (on[u]) {
                        low[v] = Math.min(low[v], index[u]);
                    }
                    continue;
                }
                depth--;
                if (depth > 0)
                    low[work[depth - 1]] = Math.min(low[work[depth - 1]], low[v]);
                if (low[v] != index[v])
                    continue;
                List<Integer> members = new ArrayList<>();
                int u;
                do {
                    u = stack[--top];
                    on[u] = false;
                    members.add(u);
                } while (u != v);
                boolean loop = members.size() > 1;
                if (!loop)
                    for (int k : next[v])
                        loop |= k == v;
                found.add(new Group(members.stream().mapToInt(Integer::intValue).sorted().toArray(), loop));
            }
        }
        Collections.reverse(found);
        return found;
    }
}
