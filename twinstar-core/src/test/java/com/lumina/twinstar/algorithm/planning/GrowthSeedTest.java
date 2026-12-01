package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.TestGraphs;
import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.LogMath;
import com.lumina.twinstar.algorithm.model.Overlay;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1 grain → 7 grain takes nothing from outside, yet it makes grain as long as one is there. Priced
 * as impossible, it made everything downstream impossible too, and routes were then picked among
 * impossible ones: filling and emptying a cell round and round instead of the recipe that makes it.
 */
class GrowthSeedTest {
    static final int GRAIN = 1, EMPTY_CELL = 2, FLUID = 3, FULL_CELL = 4;
    static final int GROW = 0, FILL = 1, EMPTY = 2, PRODUCE = 3;

    private static TestGraphs graph() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(GRAIN, 1).output(GRAIN, 7));
        g.pattern(b -> b.input(EMPTY_CELL, 1).input(FLUID, 1000).output(FULL_CELL, 1));
        g.pattern(b -> b.input(FULL_CELL, 1).output(FLUID, 1000));
        g.pattern(b -> b.input(GRAIN, 4).output(FULL_CELL, 1));
        return g.stock(GRAIN, 1).stock(EMPTY_CELL, 100);
    }

    @Test
    void aGrowingLoopWithItsSeedInStockCanBeMade() {
        Snapshot s = graph().flush();
        assertNotEquals(LogMath.INF, s.logCost(GRAIN));
        assertNotEquals(LogMath.INF, s.logCost(FULL_CELL));
        assertNotEquals(LogMath.INF, s.logCost(FLUID));
    }

    @Test
    void theFluidComesFromTheRecipeThatMakesIt() {
        TestGraphs g = graph();
        Snapshot s = g.flush();
        Plan p = Planner.plan(s, g.stockSnapshot(), FLUID, Amount.of(2000), new Overlay(), Deadline.NONE);
        assertTrue(p.isComplete(), p.toString());
        assertEquals(Amount.of(2), p.patternTimes.get(PRODUCE));
        assertEquals(Amount.ZERO, p.patternTimes.get(FILL));
    }

    @Test
    void aLoopThatEatsMoreThanItMakesStaysImpossible() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(GRAIN, 2).output(GRAIN, 1));
        Snapshot s = g.stock(GRAIN, 1).flush();
        // mined or impossible, never free
        assertTrue(s.isMined(GRAIN) || s.logCost(GRAIN) == LogMath.INF, "cost " + s.logCost(GRAIN));
    }
}
