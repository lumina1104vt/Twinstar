package com.lumina.twinstar.requests;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.google.common.collect.ImmutableSet;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import com.lumina.twinstar.algorithm.ae2.PlanWrapper;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * What the network is asked to keep in stock: per item or fluid a target amount, a batch size and a switch. Once in a while the
 * service calls {@link #tick}: for every switched-on request the network's cached stock is read (one lookup, no scan), and only a
 * request that is below its target does anything: one calculation for at most a batch, then a job. While that runs the request
 * asks for nothing more; a failed try (no pattern, no materials) waits longer each time (5 s, 10 s, then 20 s at most).
 * <p>
 * Example: iron ingots, target 1000, batch 200. The network holds 150: 850 are missing, so one job for 200 is asked for. When it
 * is done and the stock is still short, the next one follows. With no pattern for iron ingots the request shows "waiting" and
 * tries again after 5 seconds, then 10, instead of calculating every tick.
 * <p>
 * It is the crafting requester of the jobs it asks for, standing in the grid as the hub's node.
 */
public final class RequestBook implements ICraftingRequester {
    public static final int MAX_REQUESTS = 64;
    /** ticks: the first wait after a failed try; doubles each failure up to {@link #MAX_BACKOFF} */
    static final long BASE_BACKOFF = 100;
    static final long MAX_BACKOFF = 400;
    /** ticks to wait after the world was loaded (a job of before is not known any more); after a job ends it looks again at once */
    static final long AFTER_LOAD = 600;
    /** calculations running at once for the whole book */
    static final int MAX_CALCULATING = 8;

    /** What one request shows. */
    public enum State {
        /** switched off */
        OFF,
        /** the stock is at the target (or nothing is going on) */
        IDLE,
        /** a calculation or a job is running */
        WORKING,
        /** the last try failed: it tries again when the wait is over */
        WAITING
    }

    /** One request and what is going on for it. */
    public static final class Request {
        public final AEKey key;
        public long target;
        /** most asked for at once; 0 = no limit */
        public long batch;
        public boolean enabled = true;
        private @Nullable Future<ICraftingPlan> plan;
        private @Nullable ICraftingLink link;
        private long waitUntil;
        private int failures;
        private boolean tried;

        Request(AEKey key, long target, long batch) {
            this.key = key;
            this.target = target;
            this.batch = batch;
        }

        boolean busy() {
            return plan != null || link != null;
        }
    }

    /** One line for the screen. */
    public record Info(AEKey key, long target, long batch, boolean enabled, State state, long stock) {
    }

    private final Supplier<@Nullable IGridNode> node;
    private final List<Request> requests = new ArrayList<>();
    private final Runnable changed;

    /**
     * @param node    the grid node the jobs are asked for from (the hub's)
     * @param changed called when the list changed (it is saved)
     */
    public RequestBook(Supplier<@Nullable IGridNode> node, Runnable changed) {
        this.node = node;
        this.changed = changed;
    }

    public List<Request> requests() {
        return requests;
    }

    public boolean isEmpty() {
        return requests.isEmpty();
    }

    // ───────────────────────────── editing ─────────────────────────────

    /** Adds a request, or updates the one that is already there for the key. False when the list is full. */
    public boolean put(AEKey key, long target, long batch) {
        target = Math.max(0, target);
        batch = Math.max(0, batch);
        for (Request r : requests)
            if (r.key.equals(key)) {
                r.target = target;
                r.batch = batch;
                changed.run();
                return true;
            }
        if (requests.size() >= MAX_REQUESTS)
            return false;
        requests.add(new Request(key, target, batch));
        changed.run();
        return true;
    }

    public void set(int index, long target, long batch, boolean enabled) {
        if (index < 0 || index >= requests.size())
            return;
        Request r = requests.get(index);
        r.target = Math.max(0, target);
        r.batch = Math.max(0, batch);
        r.enabled = enabled;
        changed.run();
    }

    public void remove(int index) {
        if (index < 0 || index >= requests.size())
            return;
        Request r = requests.remove(index);
        cancel(r);
        changed.run();
    }

    private static void cancel(Request r) {
        if (r.plan != null)
            r.plan.cancel(true);
        r.plan = null;
        // a job already submitted runs on: it was asked for, and its products are welcome
        r.link = null;
    }

    /** Lets go of everything in flight (the grid is going away). */
    public void clear() {
        for (Request r : requests)
            cancel(r);
        requests.clear();
    }

    // ───────────────────────────── the check ─────────────────────────────

    /**
     * Looks at every request once. The caller runs it a few times a second.
     *
     * @param now the world's game time
     */
    public void tick(IGrid grid, ServerLevel level, IActionSource source, long now) {
        if (requests.isEmpty())
            return;
        var crafting = grid.getCraftingService();
        var cached = grid.getStorageService().getCachedInventory();
        int calculating = 0;
        for (Request r : requests)
            if (r.plan != null)
                calculating++;
        for (Request r : requests) {
            if (r.link != null && (r.link.isDone() || r.link.isCanceled())) {
                boolean done = r.link.isDone();
                r.link = null;
                r.waitUntil = now;
                if (done)
                    r.failures = 0;
            }
            if (r.plan != null && r.plan.isDone()) {
                ICraftingPlan plan = null;
                try {
                    plan = r.plan.get();
                } catch (Exception e) {
                    // cancelled or the calculation failed: an unusable plan
                }
                r.plan = null;
                calculating--;
                long need = missing(r, cached.get(r.key));
                long amount = plan != null && !plan.simulation() && need > 0 ? PlanWrapper.amountToKeep(plan, need) : 0;
                if (amount > 0 && amount > plan.finalOutput().amount()) {
                    r.plan = crafting.beginCraftingCalculation(level, () -> source, r.key, amount, CalculationStrategy.CRAFT_LESS);
                    calculating++;
                } else if (amount > 0) {
                    var result = crafting.submitJob(plan, this, null, false, source);
                    if (result.successful() && result.link() != null) {
                        r.link = result.link();
                        r.failures = 0;
                    } else {
                        fail(r, now);
                    }
                } else if (need > 0) {
                    fail(r, now);
                } else {
                    r.waitUntil = now;
                }
            }
            if (!r.enabled || r.busy() || now < r.waitUntil || calculating >= MAX_CALCULATING)
                continue;
            long need = missing(r, cached.get(r.key));
            if (need <= 0) {
                r.tried = false;
                continue;
            }
            r.tried = true;
            r.plan = crafting.beginCraftingCalculation(level, () -> source, r.key, need, CalculationStrategy.CRAFT_LESS);
            calculating++;
        }
    }

    private static long missing(Request r, long stock) {
        long need = Math.max(0, r.target - stock);
        return r.batch > 0 ? Math.min(need, r.batch) : need;
    }

    private static void fail(Request r, long now) {
        r.failures++;
        r.waitUntil = now + Math.min(MAX_BACKOFF, BASE_BACKOFF << Math.min(r.failures - 1, 6));
    }

    /** For the screen: every request with what it shows. */
    public List<Info> infos(IGrid grid, long now) {
        var cached = grid.getStorageService().getCachedInventory();
        List<Info> out = new ArrayList<>(requests.size());
        for (Request r : requests) {
            long stock = cached.get(r.key);
            State state;
            if (!r.enabled)
                state = State.OFF;
            else if (r.busy())
                state = State.WORKING;
            else if (r.tried && now < r.waitUntil && r.failures > 0)
                state = State.WAITING;
            else
                state = State.IDLE;
            out.add(new Info(r.key, r.target, r.batch, r.enabled, state, stock));
        }
        return out;
    }

    // ───────────────────────────── saving ─────────────────────────────

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        ListTag list = new ListTag();
        for (Request r : requests) {
            CompoundTag t = new CompoundTag();
            t.put("key", r.key.toTagGeneric(registries));
            t.putLong("target", r.target);
            t.putLong("batch", r.batch);
            t.putBoolean("on", r.enabled);
            list.add(t);
        }
        tag.put("requests", list);
        return tag;
    }

    /** Replaces the list with a saved one; a job of before is not known any more, so each request waits a little first. */
    public void load(@Nullable CompoundTag tag, long now, HolderLookup.Provider registries) {
        clear();
        if (tag == null)
            return;
        for (Tag raw : tag.getList("requests", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) raw;
            AEKey key = AEKey.fromTagGeneric(registries, t.getCompound("key"));
            if (key == null || requests.size() >= MAX_REQUESTS)
                continue;
            Request r = new Request(key, t.getLong("target"), t.getLong("batch"));
            r.enabled = t.getBoolean("on");
            r.waitUntil = now + AFTER_LOAD;
            requests.add(r);
        }
    }

    // ───────────────────────────── the requester of the jobs ─────────────────────────────

    @Override
    public ImmutableSet<ICraftingLink> getRequestedJobs() {
        ImmutableSet.Builder<ICraftingLink> out = ImmutableSet.builder();
        for (Request r : requests)
            if (r.link != null && !r.link.isDone() && !r.link.isCanceled())
                out.add(r.link);
        return out.build();
    }

    /** What the job makes goes into network storage, so none is taken here. */
    @Override
    public long insertCraftedItems(ICraftingLink link, AEKey what, long amount, Actionable mode) {
        return 0;
    }

    @Override
    public void jobStateChange(ICraftingLink link) {
        // looked at in tick: a finished or cancelled link is let go there
    }

    @Override
    public @Nullable IGridNode getActionableNode() {
        return node.get();
    }
}
