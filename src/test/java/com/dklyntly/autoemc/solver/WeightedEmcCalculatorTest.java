package com.dklyntly.autoemc.solver;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class WeightedEmcCalculatorTest {
    @Test void fluidUnitsAreNotItemCounts() { assertEquals(500L, WeightedEmcCalculator.cost(Map.of("water", 1000), Map.of("water", 1L), 2)); }
    @Test void returnedContainersAreSignedCredits() { assertEquals(32L, WeightedEmcCalculator.cost(Map.of("milkBucket", 1, "bucket", -1), Map.of("milkBucket", 800L, "bucket", 768L), 1)); }
    @Test void multiplicityIsPreserved() { assertEquals(72L, WeightedEmcCalculator.cost(Map.of("nugget", 9), Map.of("nugget", 8L), 1)); }
    @Test void freeOrNegativeRecipeIsNotPriced() { assertNull(WeightedEmcCalculator.cost(Map.of("a", 1, "b", -1), Map.of("a", 2L, "b", 3L), 1)); }
    @Test void unknownCreditCannotBeIgnored() { assertNull(WeightedEmcCalculator.cost(Map.of("a", 1, "b", -1), Map.of("a", 2L), 1)); }
    @Test void overflowIsNotTurnedIntoAnEmcValue() { assertNull(WeightedEmcCalculator.cost(Map.of("a", 2), Map.of("a", Long.MAX_VALUE), 1)); }
    @Test void subunitOutputCannotCreateEmc() { assertNull(WeightedEmcCalculator.cost(Map.of("a", 1), Map.of("a", 1L), 64)); }
    @Test void intermediateGroupsRetainOutputCount() { assertEquals(8L, WeightedEmcCalculator.cost(Map.of("group", 2), Map.of("group", 32L), 8)); }
}
