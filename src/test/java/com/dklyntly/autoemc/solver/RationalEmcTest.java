package com.dklyntly.autoemc.solver;
import org.junit.jupiter.api.Test;
import java.math.BigInteger;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class RationalEmcTest {
    @Test void fluidSubunitsSurviveUntilFinalItem() {
        RationalEmc fluid = RationalEmc.cost(Map.of("item", 1), Map.of(), Map.of("item", 1L), 1000);
        assertEquals(new RationalEmc(BigInteger.ONE, BigInteger.valueOf(1000)), fluid);
        assertNull(fluid.whole());
        assertEquals(1L, RationalEmc.cost(Map.of("fluid", 1000), Map.of("fluid", fluid), Map.of(), 1).whole());
    }
    @Test void mixedOutputsUseTheUpstreamGroupCounts() {
        RationalEmc group = RationalEmc.cost(Map.of("input", 1), Map.of(), Map.of("input", 64L), 8);
        assertEquals(8L, RationalEmc.cost(Map.of("group", 2), Map.of("group", group), Map.of(), 2).whole());
    }
    @Test void creditsRemainExactAcrossGroups() {
        assertEquals(32L, RationalEmc.cost(Map.of("bucket", -1, "filled", 1), Map.of(), Map.of("bucket", 768L, "filled", 800L), 1).whole());
    }
    @Test void fractionsAreReducedAndComparedExactly() {
        assertEquals(new RationalEmc(BigInteger.ONE, BigInteger.valueOf(3)), new RationalEmc(BigInteger.valueOf(2), BigInteger.valueOf(6)));
        assertTrue(new RationalEmc(BigInteger.ONE, BigInteger.valueOf(3)).compareTo(new RationalEmc(BigInteger.ONE, BigInteger.valueOf(4))) > 0);
    }
    @Test void overflowingIntermediateMayProduceAValidFinalItem() {
        RationalEmc large = RationalEmc.cost(Map.of("input", 4), Map.of(), Map.of("input", Long.MAX_VALUE / 2), 1);
        assertNull(large.whole()); assertEquals(Long.MAX_VALUE / 2, large.divide(4).whole());
    }
    @Test void zeroCostCatalystCannotCreateAnItemPrice() {
        assertNull(RationalEmc.cost(Map.of("in", 1, "returned", -1), Map.of(), Map.of("in", 417792L, "returned", 417792L), 1));
    }
}
