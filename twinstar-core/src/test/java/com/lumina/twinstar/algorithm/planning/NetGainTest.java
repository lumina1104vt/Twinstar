package com.lumina.twinstar.algorithm.planning;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NetGainTest {
    @Test
    void orderStaysWhenNoStockIsUsedUp() {
        assertEquals(600, Plan.amountForNetGain(600, 0));
        assertEquals(600, Plan.amountForNetGain(600, -50));
    }

    @Test
    void orderGrowsByTheShareThatIsUsedUp() {
        assertEquals(1200, Plan.amountForNetGain(600, 300));
        assertEquals(5, Plan.amountForNetGain(3, 1));
    }

    @Test
    void nothingIsOrderedWhenTheStockCannotGrow() {
        assertEquals(0, Plan.amountForNetGain(600, 600));
    }
}
