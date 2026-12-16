package com.dklyntly.autoemc.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BaselinePrecedenceTest {
    @Test
    void narrowerTagWinsOverHigherParentValue() {
        // ProjectE Integration's farmersdelight data prices #crops/rice at 1; Pam's priced all #crops at 16.
        Long best = null;
        int bestDepth = -1;
        for (Object[] match : new Object[][]{{"crops", 16L}, {"crops/rice", 1L}}) {
            int depth = BaselinePrecedence.depth((String) match[0]);
            long value = (Long) match[1];
            if (BaselinePrecedence.replaces(best, bestDepth, value, depth)) {
                best = value;
                bestDepth = depth;
            }
        }
        assertEquals(1L, best);
    }

    @Test
    void sameDepthKeepsHighestValue() {
        assertTrue(BaselinePrecedence.replaces(128L, 1, 412L, 1));
        assertFalse(BaselinePrecedence.replaces(412L, 1, 128L, 1));
        assertFalse(BaselinePrecedence.replaces(1L, 1, 16L, 0));
    }

    @Test
    void broadPamTagsNeedPamCrops() {
        assertTrue(BaselinePrecedence.pamOnlyTag("c", "seeds", false));
        assertTrue(BaselinePrecedence.pamOnlyTag("forge", "crops", false));
        assertFalse(BaselinePrecedence.pamOnlyTag("forge", "crops", true));
        assertFalse(BaselinePrecedence.pamOnlyTag("c", "crops/rice", false));
    }
}
