package com.lumina.twinstar.order;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanDepsTest {
    // 0 <- 1, 2; 1 <- 3; 2 <- 3; 3 <- 4
    private final PlanDeps deps = new PlanDeps(List.of(List.of(1, 2), List.of(3), List.of(3), List.of(4), List.of()));

    @Test
    void sharedMaterialIsOpenedOnce() {
        var lines = deps.trace(0, Set.of());
        assertEquals(List.of(0, 1, 3, 4, 2, 3), lines.stream().map(PlanDeps.Line::item).toList());
        assertTrue(lines.get(5).shared());
    }

    @Test
    void shortageAffectsEverythingMadeFromIt() {
        assertEquals("{0, 1, 2, 3}", deps.affected(Set.of(4)).toString());
    }

    @Test
    void rawMaterialTracesWhatUsesIt() {
        assertEquals(List.of(4, 3, 1, 0, 2, 0), deps.trace(4, Set.of()).stream().map(PlanDeps.Line::item).toList());
    }

    @Test
    void cycleEnds() {
        var loop = new PlanDeps(List.of(List.of(1), List.of(0)));
        assertEquals(3, loop.trace(0, Set.of()).size());
    }
}
