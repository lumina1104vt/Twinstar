package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.AmountMap;
import com.lumina.twinstar.algorithm.model.Mem;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The result of planning one order. Everything the executor and the confirm screen need; item and
 * pattern ids refer to the snapshot of {@link #snapshotVersion}.
 */
public final class Plan {
    public final long snapshotVersion;
    public final int target;
    public final Amount amount;
    /** pattern → runs */
    public final AmountMap patternTimes;
    /** items taken from network storage (including {@link #drawLater}) */
    public final AmountMap pulled;
    /**
     * the part of {@link #pulled} that comes from infinite sources: not pulled at submit but drawn
     * while the job runs (an astronomical amount could never be pulled through AE2's long API)
     */
    public final AmountMap drawLater;
    /** shortages (raw level) */
    public final AmountMap missing;
    /** what is left in the CPU at the end and goes back to the network (leftovers, catalysts, containers, seeds) */
    public final AmountMap leftover;
    /**
     * black-hole capacity, in AE2's CPU bytes: what the plan asks for of every item (from stock or
     * made; one byte per item, per bucket of fluid), one per run, eight per item and pattern of the plan
     */
    public final Amount usage;
    /** firing orders for policy cycles the plain executor rules would get stuck on; key = scc index */
    public final Map<Integer, CycleContract> contracts;
    /** the seeds each policy cycle starts from (the planner picks among the loop's rotations); key = scc index */
    public final Map<Integer, AmountMap> loopSeeds;
    /**
     * substitutes taken from storage in place of a slot's own item (own item → substitute → amount): the executor uses
     * these up first
     */
    public final Map<Integer, AmountMap> standIns;
    /** items a pattern of this plan gives back to its own inputs (the bucket of a water bucket): only seeds are planned */
    public final List<Recycle> recycles;
    /**
     * Machine patterns of this plan whose machine has no interface on the grid: pattern → the
     * machine's item id. Set on the best plan shown when no plan without them could be made.
     */
    public final Map<Integer, Integer> missingMachines;

    /**
     * One loop of an item the plan uses again: {@code seed} of {@code item} starts it, the rest of the
     * demand is what the loop gives back while the job runs. The seed is for the loop's own
     * {@code patterns} only until they have all run.
     */
    public record Recycle(int item, Amount seed, int[] patterns) {
        public boolean has(int pattern) {
            for (int p : patterns)
                if (p == pattern)
                    return true;
            return false;
        }

        @Override
        public String toString() {
            return "Recycle{" + item + " seed " + seed + ", patterns " + Arrays.toString(patterns) + "}";
        }
    }

    Plan(long snapshotVersion, int target, Amount amount, AmountMap patternTimes, AmountMap pulled, AmountMap drawLater,
         AmountMap missing, AmountMap leftover, Amount usage, Map<Integer, CycleContract> contracts,
         Map<Integer, AmountMap> loopSeeds, List<Recycle> recycles, Map<Integer, AmountMap> standIns) {
        this.snapshotVersion = snapshotVersion;
        this.target = target;
        this.amount = amount;
        this.patternTimes = patternTimes;
        this.pulled = pulled;
        this.drawLater = drawLater;
        this.missing = missing;
        this.leftover = leftover;
        this.usage = usage;
        this.contracts = Map.copyOf(contracts);
        this.loopSeeds = Map.copyOf(loopSeeds);
        this.recycles = List.copyOf(recycles);
        this.standIns = Map.copyOf(standIns);
        this.missingMachines = Map.of();
    }

    private Plan(Plan p, Map<Integer, Integer> missingMachines) {
        this.snapshotVersion = p.snapshotVersion;
        this.target = p.target;
        this.amount = p.amount;
        this.patternTimes = p.patternTimes;
        this.pulled = p.pulled;
        this.drawLater = p.drawLater;
        this.missing = p.missing;
        this.leftover = p.leftover;
        this.usage = p.usage;
        this.contracts = p.contracts;
        this.loopSeeds = p.loopSeeds;
        this.recycles = p.recycles;
        this.standIns = p.standIns;
        this.missingMachines = Map.copyOf(missingMachines);
    }

    /**
     * What to order so that the stock grows by {@code need}, given that an order of {@code need} uses up {@code consumed} of the
     * item's own stock without giving it back (a loop feeding on what is there). Scaled by that ratio, so it may overshoot.
     *
     * @return 0 when such an order does not add to the stock at all
     */
    public static long amountForNetGain(long need, long consumed) {
        if (consumed <= 0)
            return need;
        if (consumed >= need)
            return 0;
        BigInteger gain = BigInteger.valueOf(need - consumed);
        BigInteger amount = BigInteger.valueOf(need).multiply(BigInteger.valueOf(need)).add(gain).subtract(BigInteger.ONE).divide(gain);
        return amount.min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
    }

    /** A running job's plan read back from a save (ids already those of the restored job). */
    public static Plan restore(int target, Amount amount, AmountMap patternTimes, AmountMap pulled, AmountMap drawLater,
                               AmountMap leftover, Amount usage, Map<Integer, CycleContract> contracts,
                               Map<Integer, AmountMap> loopSeeds, List<Recycle> recycles,
                               Map<Integer, AmountMap> standIns) {
        return new Plan(-1, target, amount, patternTimes, pulled, drawLater, new AmountMap(), leftover, usage, contracts,
                loopSeeds, recycles, standIns);
    }

    /** This plan with the machines it lacks marked (it cannot run until they are there). */
    public Plan withMissingMachines(Map<Integer, Integer> missingMachines) {
        return new Plan(this, missingMachines);
    }

    /** Java memory of this plan (see {@link Mem}): its amount maps, and loops. */
    public long memoryBytes() {
        long b = Mem.obj(4 + 4 * 8) + amount.memoryBytes() + patternTimes.memoryBytes() + pulled.memoryBytes()
                + drawLater.memoryBytes() + missing.memoryBytes() + leftover.memoryBytes() + usage.memoryBytes();
        for (CycleContract c : contracts.values())
            b += Mem.obj(12) + Mem.ints(c.patterns()) + Mem.refs(c.batches().length) + batchBytes(c.batches());
        b += 3L * Mem.obj(16) + contracts.size() * 2L * Mem.obj(4);
        for (AmountMap m : loopSeeds.values())
            b += m.memoryBytes();
        for (AmountMap m : standIns.values())
            b += Mem.obj(16) + m.memoryBytes();
        for (Recycle r : recycles)
            b += Mem.obj(12) + r.seed().memoryBytes() + Mem.ints(r.patterns());
        b += Mem.refs(recycles.size()) + (long) (loopSeeds.size() + missingMachines.size()) * Mem.obj(16);
        return b;
    }

    private static long batchBytes(Amount[] batches) {
        long b = 0;
        for (Amount a : batches)
            b += a.memoryBytes();
        return b;
    }

    /** Can be made with what the network has (materials and machines). */
    public boolean isComplete() {
        return missing.isEmpty() && missingMachines.isEmpty();
    }

    @Override
    public String toString() {
        return "Plan{target=" + target + " ×" + amount + ", runs=" + patternTimes + ", pulled=" + pulled
                + ", missing=" + missing + ", leftover=" + leftover + ", usage=" + usage
                + (recycles.isEmpty() ? "" : ", recycles=" + recycles)
                + "}";
    }
}
