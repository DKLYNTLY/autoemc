package com.dklyntly.autoemc.solver;

import java.util.List;
import java.util.Map;

/** Pure, deterministic EMC arithmetic shared by the live scanner and tests. */
public final class NetEmcCalculator {
    private NetEmcCalculator() {
    }

    public static Long cheapestOption(List<String> options, Map<String, Long> values) {
        Long cheapest = null;
        for (String option : options) {
            Long value = values.get(option);
            if (value != null && value.longValue() > 0L
                    && (cheapest == null || value.longValue() < cheapest.longValue())) {
                cheapest = value;
            }
        }
        return cheapest;
    }

    public static long addSaturated(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) {
            return Long.MAX_VALUE;
        }
        return left + right;
    }

    public static long multiplySaturated(long value, int count) {
        if (count <= 0 || value <= 0L) {
            return 0L;
        }
        if (value > Long.MAX_VALUE / count) {
            return Long.MAX_VALUE;
        }
        return value * count;
    }

    /** Returned items and catalysts are credits, but may never make a recipe negative. */
    public static long perOutput(long consumed, long returned, int outputCount) {
        long net = Math.max(0L, consumed - Math.min(consumed, Math.max(0L, returned)));
        if (net == 0L) {
            return 0L;
        }
        return Math.max(1L, net / Math.max(1, outputCount));
    }

    public static Long betterCandidate(Long current, long candidate) {
        if (candidate <= 0L) {
            return current;
        }
        return current == null || candidate < current.longValue() ? candidate : current;
    }
}
