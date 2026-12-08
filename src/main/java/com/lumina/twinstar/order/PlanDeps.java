package com.lumina.twinstar.order;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * Who is made from what in a plan, by item index: a read-only index for the plan screen's dependency trace and highlighting.
 * Every walk visits an item once, so cycles and widely shared materials stay cheap.
 */
public final class PlanDeps {
    /** lines of a trace at most */
    public static final int MAX_LINES = 500;

    private final List<List<Integer>> materials;
    private final List<List<Integer>> users;

    /** @param materials for each item, the items it is made from */
    public PlanDeps(List<List<Integer>> materials) {
        this.materials = materials;
        this.users = new ArrayList<>();
        for (int i = 0; i < materials.size(); i++)
            users.add(new ArrayList<>());
        for (int i = 0; i < materials.size(); i++)
            for (int m : materials.get(i))
                users.get(m).add(i);
    }

    public static PlanDeps of(PlanGraph graph) {
        List<List<Integer>> materials = new ArrayList<>();
        for (int i = 0; i < graph.items().size(); i++)
            materials.add(new ArrayList<>());
        for (PlanGraph.Recipe recipe : graph.recipes())
            for (PlanGraph.Flow out : recipe.outputs())
                if (out.kind() == 0)
                    for (PlanGraph.Flow in : recipe.inputs()) {
                        List<Integer> list = materials.get(out.item());
                        if (in.item() != out.item() && !list.contains(in.item()))
                            list.add(in.item());
                    }
        return new PlanDeps(materials);
    }

    public boolean hasMaterials(int item) {
        return !materials.get(item).isEmpty();
    }

    /** Everything above and below an item, itself included. */
    public BitSet related(int item) {
        BitSet set = reach(materials, List.of(item));
        set.or(reach(users, List.of(item)));
        return set;
    }

    /** What cannot be finished because of these: everything made from them, directly or not (themselves excluded). */
    public BitSet affected(Set<Integer> missing) {
        BitSet set = reach(users, missing);
        missing.forEach(set::clear);
        return set;
    }

    private static BitSet reach(List<List<Integer>> edges, Iterable<Integer> from) {
        BitSet seen = new BitSet();
        Deque<Integer> todo = new ArrayDeque<>();
        for (int i : from) {
            seen.set(i);
            todo.add(i);
        }
        while (!todo.isEmpty())
            for (int next : edges.get(todo.pop()))
                if (!seen.get(next)) {
                    seen.set(next);
                    todo.add(next);
                }
        return seen;
    }

    /**
     * One line of a trace.
     *
     * @param shared listed above already, so not opened again (this also ends cycles)
     * @param last   the last child of its parent
     */
    public record Line(int item, int depth, boolean shared, boolean parent, boolean last) {
    }

    /**
     * The tree under an item, depth first: what it is made from, or, for something nothing makes, what it is used in.
     *
     * @param folded items whose branch is closed
     */
    public List<Line> trace(int root, Set<Integer> folded) {
        List<List<Integer>> edges = hasMaterials(root) ? materials : users;
        List<Line> lines = new ArrayList<>();
        BitSet opened = new BitSet();
        Deque<Line> todo = new ArrayDeque<>();
        todo.push(new Line(root, 0, false, false, true));
        while (!todo.isEmpty() && lines.size() < MAX_LINES) {
            Line at = todo.pop();
            List<Integer> children = edges.get(at.item());
            boolean shared = opened.get(at.item()) && !children.isEmpty();
            lines.add(new Line(at.item(), at.depth(), shared, !shared && !children.isEmpty(), at.last()));
            if (shared || folded.contains(at.item()))
                continue;
            opened.set(at.item());
            for (int i = children.size() - 1; i >= 0; i--)
                todo.push(new Line(children.get(i), at.depth() + 1, false, false, i == children.size() - 1));
        }
        return lines;
    }
}
