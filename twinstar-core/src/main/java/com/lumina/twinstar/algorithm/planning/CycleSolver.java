package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.cache.Scc;
import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.AmountMap;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.InputKind;
import com.lumina.twinstar.algorithm.model.Pattern;
import com.lumina.twinstar.algorithm.model.Rational;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * D — policy cycles. To B a cycle is one macro pattern: per-run external inputs plus a fixed set of
 * startup seeds. Here its runs are counted ({@link #runs}) and, when the executor's plain rules
 * ("run what can run, protect the seeds") would get stuck, an order is found for it ({@link #verify}).
 */
public final class CycleSolver {
    private static final int MAX_SWEEPS = 10_000;

    private CycleSolver() {
    }

    /**
     * Runs of each loop pattern so the loop adds at least {@code demand[i]} of member i; null if it cannot. One way for
     * every loop, small or big: demand is passed round until nothing is short. A step without a loop is the same thing
     * done once.
     */
    public static Amount @Nullable [] runs(Scc s, Amount[] demand) {
        return runs(s, demand, Deadline.NONE);
    }

    /** Recipe recounts after which a loop counts as not converging. */
    private static final int MAX_UPDATES = 5_000_000;

    /**
     * As above, within {@code dl}. Round after round every pattern whose neighbours changed is given exactly the runs its
     * own members still need, given what all the others make and eat: more, or fewer where another pattern's second
     * product now covers some of it. A round that no longer raises the total is two patterns pushing each other to and
     * fro: from then on runs only grow, which always ends. At last whatever can be taken back with everything still
     * covered is taken back. Run counts are whole numbers throughout.
     */
    public static Amount @Nullable [] runs(Scc s, Amount[] demand, Deadline dl) {
        LoopCount c = new LoopCount(s, demand, dl);
        return c.raise() && c.trim() ? c.runs() : null;
    }

    /** The state of one count: the runs so far and what they add of each member. */
    private static final class LoopCount {
        private final Deadline dl;
        private final int n;
        private final int[][] members;          // per pattern: the members it changes
        private final Rational[][] nets;        // and by how much per run
        private final int[][] touching;         // per member: the patterns that change it
        private final int[][] owned;            // per pattern: places in members[j] of those it is the policy of
        private final Rational[] want;
        private final Rational[] have;          // per member: net of all runs so far
        private final BigInteger[] runs;
        private final boolean[] dirty;
        private final int bits;
        private BigInteger total = BigInteger.ZERO;
        private int updates;

        LoopCount(Scc s, Amount[] demand, Deadline dl) {
            this.dl = dl;
            int k = s.memberCount();
            n = s.patternCount();
            members = new int[n][];
            nets = new Rational[n][];
            owned = new int[n][];
            List<List<Integer>> by = new ArrayList<>(k);
            for (int i = 0; i < k; i++)
                by.add(new ArrayList<>(2));
            for (int j = 0; j < n; j++) {
                List<Integer> r = new ArrayList<>();
                for (int i = 0; i < k; i++)
                    if (s.net(i, j).signum() != 0 || s.policy(i) == s.pattern(j))
                        r.add(i);
                members[j] = r.stream().mapToInt(Integer::intValue).toArray();
                nets[j] = new Rational[members[j].length];
                List<Integer> own = new ArrayList<>();
                for (int t = 0; t < members[j].length; t++) {
                    int i = members[j][t];
                    nets[j][t] = s.net(i, j);
                    by.get(i).add(j);
                    if (s.policy(i) == s.pattern(j))
                        own.add(t);
                }
                owned[j] = own.stream().mapToInt(Integer::intValue).toArray();
            }
            touching = new int[k][];
            for (int i = 0; i < k; i++)
                touching[i] = by.get(i).stream().mapToInt(Integer::intValue).toArray();
            want = new Rational[k];
            have = new Rational[k];
            int longest = 0;
            for (int i = 0; i < k; i++) {
                want[i] = Rational.of(demand[i]);
                have[i] = Rational.ZERO;
                longest = Math.max(longest, demand[i].bigValue().bitLength());
            }
            bits = longest;
            runs = new BigInteger[n];
            Arrays.fill(runs, BigInteger.ZERO);
            dirty = new boolean[n];
            Arrays.fill(dirty, true);
        }

        /** Runs j needs so that the member at place t is covered, the others as they are; null: it cannot. */
        private @Nullable BigInteger needFor(int j, int t) {
            int i = members[j][t];
            Rational per = nets[j][t];
            Rational rest = want[i].sub(have[i]);
            if (runs[j].signum() > 0)
                rest = rest.add(per.mul(whole(runs[j])));
            if (rest.signum() <= 0)
                return BigInteger.ZERO;
            return per.signum() <= 0 ? null : rest.div(per).ceil();
        }

        private static Rational whole(BigInteger v) {
            return Rational.of(v, BigInteger.ONE);
        }

        private void set(int j, BigInteger to) {
            Rational change = whole(to.subtract(runs[j]));
            for (int t = 0; t < members[j].length; t++) {
                if (nets[j][t].signum() == 0)
                    continue;
                int i = members[j][t];
                have[i] = have[i].add(nets[j][t].mul(change));
                for (int other : touching[i])
                    if (other != j)
                        dirty[other] = true;
            }
            total = total.add(to).subtract(runs[j]);
            runs[j] = to;
        }

        boolean raise() {
            boolean mayLower = true;
            BigInteger before = null;
            while (true) {
                boolean moved = false;
                for (int j = 0; j < n; j++) {
                    if (!dirty[j])
                        continue;
                    dirty[j] = false;
                    if ((++updates & 255) == 0)
                        dl.checkHard();
                    if (updates > MAX_UPDATES)
                        return false;
                    BigInteger need = BigInteger.ZERO;
                    for (int t : owned[j]) {
                        BigInteger r = needFor(j, t);
                        if (r == null)
                            return false;
                        need = need.max(r);
                    }
                    if (!mayLower)
                        need = need.max(runs[j]);
                    if (need.equals(runs[j]))
                        continue;
                    if (need.bitLength() > bits + 4096)
                        return false;       // far past the demand: the loop eats more than it makes
                    set(j, need);
                    moved = true;
                }
                if (!moved)
                    break;
                if (before != null && total.compareTo(before) <= 0 && mayLower) {
                    mayLower = false;       // pushing to and fro: from here only up
                    Arrays.fill(dirty, true);
                }
                before = total;
            }
            // with lowering off, a member another pattern's run fell short of is still its own pattern's to cover
            for (int i = 0; i < have.length; i++)
                if (have[i].sub(want[i]).signum() < 0)
                    return false;
            return true;
        }

        /** Takes runs back wherever every member stays covered; runs only go down, so this ends. */
        boolean trim() {
            boolean moved = true;
            while (moved) {
                moved = false;
                dl.checkHard();
                for (int j = 0; j < n; j++) {
                    if (runs[j].signum() == 0)
                        continue;
                    BigInteger least = BigInteger.ZERO;
                    for (int t = 0; t < members[j].length && least.compareTo(runs[j]) < 0; t++) {
                        if (nets[j][t].signum() <= 0)
                            continue;       // fewer runs only leave more of it
                        least = least.max(needFor(j, t));
                    }
                    if (least.compareTo(runs[j]) < 0) {
                        set(j, least);
                        moved = true;
                    }
                }
            }
            return true;
        }

        Amount[] runs() {
            Amount[] out = new Amount[n];
            for (int j = 0; j < n; j++)
                out[j] = Amount.of(runs[j]);
            return out;
        }
    }
}
