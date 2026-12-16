package com.dklyntly.autoemc.core;

/**
 * Chooses between ProjectE Integration style baseline tags that match the same item.
 *
 * <p>A narrower tag says more about an item than its parent, so {@code #c:crops/rice=1} beats
 * {@code #c:crops=16}. Only tags at the same depth fall back to the higher value, which is what
 * AutoEMC did for every match before 3.0.1.</p>
 */
public final class BaselinePrecedence {
    private BaselinePrecedence() {
    }

    /** Number of path segments below the tag root: {@code crops} is 0, {@code crops/rice} is 1. */
    public static int depth(String tagPath) {
        int depth = 0;
        for (int i = 0; i < tagPath.length(); i++) {
            if (tagPath.charAt(i) == '/') depth++;
        }
        return depth;
    }

    /** True when a match at {@code depth} worth {@code value} should replace the current best. */
    public static boolean replaces(Long best, int bestDepth, long value, int depth) {
        return best == null || depth > bestDepth || (depth == bestDepth && value > best.longValue());
    }

    /**
     * Pam's HarvestCraft priced the whole crops and seeds tags at 16. ProjectE Integration removed that in
     * 8.1.2 because the value leaked onto other mods' crops and seeds, so AutoEMC applies those two broad
     * tags only while Pam's crops are installed.
     */
    public static boolean pamOnlyTag(String namespace, String path, boolean pamCropsLoaded) {
        return !pamCropsLoaded && ("forge".equals(namespace) || "c".equals(namespace))
                && ("crops".equals(path) || "seeds".equals(path));
    }
}
