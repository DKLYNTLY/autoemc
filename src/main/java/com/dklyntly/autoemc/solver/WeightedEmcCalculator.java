package com.dklyntly.autoemc.solver;

import java.math.BigInteger;
import java.util.Map;

/** Signed counts are returned-item credits. Never round tiny recipes upward or saturate into a price. */
public final class WeightedEmcCalculator {
    private WeightedEmcCalculator() {}
    public static Long cost(Map<String, Integer> ingredients, Map<String, Long> values, int outputCount) {
        if (outputCount <= 0 || ingredients.isEmpty()) return null;
        BigInteger total = BigInteger.ZERO;
        for (var entry : ingredients.entrySet()) {
            Long value = values.get(entry.getKey());
            if (value == null || value < 0) return null;
            total = total.add(BigInteger.valueOf(value).multiply(BigInteger.valueOf(entry.getValue())));
        }
        if (total.signum() <= 0) return null;
        BigInteger result = total.divide(BigInteger.valueOf(outputCount));
        if (result.signum() <= 0 || result.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) >= 0) return null;
        return result.longValueExact();
    }
}
