package com.lumina.twinstar.algorithm.execution;

import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.AmountMap;
import com.lumina.twinstar.algorithm.model.InputKind;
import com.lumina.twinstar.algorithm.model.Pattern;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * The substitutes a plan took from storage to stand in for a slot's own item. They are used up first: the plan counted
 * on them there, and made that much less of the item. A slot that took its own item instead would leave some other
 * pattern, one that accepts nothing else, short at the very end.
 */
final class StandIns {
    /** so much of {@code item} for one slot */
    record Take(int item, Amount amount) {
    }

    private final Map<Integer, AmountMap> planned;
    /** slot's own item → substitute → how much of it is still to stand in */
    final Map<Integer, AmountMap> left = new HashMap<>();

    StandIns(Map<Integer, AmountMap> planned) {
        this.planned = planned;
        planned.forEach((x, m) -> left.put(x, m.copy()));
    }

    /** How much of {@code item} the pattern must leave alone: it stands in for slots the pattern has none of. */
    Amount heldFrom(Pattern pat, int item) {
        Amount held = Amount.ZERO;
        for (var e : left.entrySet()) {
            Amount a = e.getValue().get(item);
            if (a.signum() > 0 && !accepts(pat, e.getKey(), item))
                held = held.add(a);
        }
        return held;
    }

    private static boolean accepts(Pattern pat, int x, int alt) {
        if (!pat.allowSubst)
            return false;
        for (int s = 0; s < pat.inputCount(); s++)
            if (pat.inputItem(s) == x && pat.inputKind(s) == InputKind.CONSUME)
                for (int a = 0; a < pat.alternativeCount(s); a++)
                    if (pat.alternative(s, a) == alt)
                        return true;
        return false;
    }

    /**
     * What slot {@code s} takes for {@code amount}, and notes it as used: first what stands in for its item, then the
     * item itself, then (substitution allowed) the other substitutes, most stocked first. {@code have}: what the
     * pattern may take of an item. Less than {@code amount} in all when the job has no more.
     */
    List<Take> take(Pattern pat, int s, Amount amount, IntFunction<Amount> have) {
        int x = pat.inputItem(s);
        Map<Integer, Amount> takes = new java.util.LinkedHashMap<>();
        Amount rest = amount;
        List<Integer> alts = new ArrayList<>();
        if (pat.allowSubst)
            for (int a = 0; a < pat.alternativeCount(s); a++)
                if (pat.alternative(s, a) != x && !alts.contains(pat.alternative(s, a)))
                    alts.add(pat.alternative(s, a));
        AmountMap mine = left.get(x);
        if (mine != null)
            for (int alt : alts) {
                Amount t = rest.min(mine.get(alt)).min(have.apply(alt)).clampNonNegative();
                if (t.signum() > 0) {
                    takes.put(alt, t);
                    mine.sub(alt, t);
                    rest = rest.sub(t);
                }
            }
        Amount own = rest.min(have.apply(x)).clampNonNegative();
        if (own.signum() > 0) {
            takes.merge(x, own, Amount::add);
            rest = rest.sub(own);
        }
        if (rest.signum() > 0) {
            alts.sort((p, q) -> have.apply(q).compareTo(have.apply(p)));
            for (int alt : alts) {
                Amount already = takes.getOrDefault(alt, Amount.ZERO);
                Amount t = rest.min(have.apply(alt).sub(already)).clampNonNegative();
                if (t.signum() > 0) {
                    takes.merge(alt, t, Amount::add);
                    rest = rest.sub(t);
                }
            }
        }
        List<Take> out = new ArrayList<>(takes.size());
        takes.forEach((item, a) -> out.add(new Take(item, a)));
        return out;
    }

    /** {@code amount} of {@code item} came back unused from a slot of {@code x}: it stands in again, up to the plan's. */
    void giveBack(int x, int item, Amount amount) {
        AmountMap all = planned.get(x);
        if (all == null || item == x)
            return;
        AmountMap mine = left.computeIfAbsent(x, k -> new AmountMap());
        Amount back = amount.min(all.get(item).sub(mine.get(item))).clampNonNegative();
        if (back.signum() > 0)
            mine.add(item, back);
    }
}
