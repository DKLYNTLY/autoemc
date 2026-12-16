package com.dklyntly.autoemc.solver;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NetEmcCalculatorTest {
    @Test
    void cheapestAlternativeWinsRegardlessOfOrder() {
        Map<String, Long> values = new HashMap<String, Long>();
        values.put("cheap", 2L);
        values.put("evertide", 417792L);
        assertEquals(2L, NetEmcCalculator.cheapestOption(Arrays.asList("evertide", "cheap"), values));
        assertEquals(2L, NetEmcCalculator.cheapestOption(Arrays.asList("cheap", "evertide"), values));
    }

    @Test
    void reusableCatalystIsRemovedFromNetCost() {
        assertEquals(2L, NetEmcCalculator.perOutput(417794L, 417792L, 1));
    }

    @Test
    void returnedContainerPreservesOnlyContentsAsNetCost() {
        assertEquals(32L, NetEmcCalculator.perOutput(800L, 768L, 1));
    }

    @Test
    void outputCountIsAppliedAfterCredits() {
        assertEquals(8L, NetEmcCalculator.perOutput(72L, 8L, 8));
    }

    @Test
    void overflowSaturates() {
        assertEquals(Long.MAX_VALUE, NetEmcCalculator.addSaturated(Long.MAX_VALUE - 1, 2));
        assertEquals(Long.MAX_VALUE, NetEmcCalculator.multiplySaturated(Long.MAX_VALUE, 2));
    }
}
