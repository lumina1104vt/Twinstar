package com.lumina.twinstar.algorithm.planning;

import com.lumina.twinstar.algorithm.TestGraphs;
import com.lumina.twinstar.algorithm.cache.Snapshot;
import com.lumina.twinstar.algorithm.model.Amount;
import com.lumina.twinstar.algorithm.model.Deadline;
import com.lumina.twinstar.algorithm.model.Overlay;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A pattern that is another one plus a gas (the blast furnace's faster recipe) is used while the gas is there. */
class BoostRouteTest {
    static final int STEEL = 0, IRON = 1, GAS = 2, SAND = 3;

    private static TestGraphs graph(long gas) {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(IRON, 1).output(STEEL, 1));
        g.pattern(b -> b.input(IRON, 1).input(GAS, 100).output(STEEL, 1));
        g.stock(IRON, 100).stock(GAS, gas);
        return g;
    }

    @Test
    void usesTheGasPatternWhileTheNetworkHasGas() {
        TestGraphs g = graph(1000);
        Snapshot snap = g.flush();
        Plan plan = Planner.plan(snap, g.stockSnapshot(), STEEL, Amount.of(5), new Overlay(), Deadline.NONE);
        assertTrue(plan.isComplete());
        assertEquals(Amount.of(500), plan.pulled.get(GAS));
    }

    @Test
    void fallsBackToThePlainPatternWithoutGas() {
        TestGraphs g = graph(0);
        Snapshot snap = g.flush();
        Plan plan = Planner.plan(snap, g.stockSnapshot(), STEEL, Amount.of(5), new Overlay(), Deadline.NONE);
        assertTrue(plan.isComplete());
        assertTrue(plan.pulled.get(GAS).isZero());
        assertEquals(Amount.of(5), plan.pulled.get(IRON));
    }

    @Test
    void otherMaterialsAreNotABoost() {
        TestGraphs g = new TestGraphs();
        g.pattern(b -> b.input(IRON, 1).output(STEEL, 1));
        g.pattern(b -> b.input(IRON, 2).input(SAND, 1).output(STEEL, 1));   // more iron: another recipe, not a boost
        g.stock(IRON, 100).stock(SAND, 100);
        Snapshot snap = g.flush();
        Plan plan = Planner.plan(snap, g.stockSnapshot(), STEEL, Amount.of(5), new Overlay(), Deadline.NONE);
        assertTrue(plan.pulled.get(SAND).isZero());
    }
}
