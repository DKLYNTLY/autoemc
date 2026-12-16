package com.dklyntly.autoemc.ownership;

import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.dklyntly.autoemc.logging.AutoEMCFileLogger;

/**
 * Decides whether a live ProjectE value should take ownership of an item that
 * AutoEMC previously generated, or whether AutoEMC should recompute and keep it.
 */
public final class EmcOwnershipArbiter {

    public enum Decision {
        KEEP_OURS,
        RELEASE_TO_LIVE
    }

    private EmcOwnershipArbiter() {
    }

    public static Decision decide(String itemId, long ourLastValue, long liveValue,
                                  AutoEMCConfig.Common config) {
        if (liveValue <= 0) {
            return Decision.KEEP_OURS;
        }
        if (ourLastValue <= 0) {
            logRelease(itemId, ourLastValue, liveValue, 0.0D, "previous AutoEMC value is unknown");
            return Decision.RELEASE_TO_LIVE;
        }
        if (liveValue == ourLastValue) {
            return Decision.KEEP_OURS;
        }

        // ProjectE will report our exact last value while our custom entry is
        // still active. Any different positive value therefore came from a
        // user, modpack, or another mapper and must take precedence regardless
        // of whether it is higher or lower than our old estimate.
        double ratio = (double) Math.max(ourLastValue, liveValue)
                / (double) Math.min(ourLastValue, liveValue);
        logRelease(itemId, ourLastValue, liveValue, ratio, "live value differs from AutoEMC's recorded value");
        return Decision.RELEASE_TO_LIVE;
    }

    private static void logRelease(String itemId, long ourLastValue, long liveValue,
                                   double ratio, String reason) {
        String ratioText = ratio <= 0.0D ? "unknown" : String.format(java.util.Locale.ROOT, "%.2fx", ratio);
        AutoEMCFileLogger.info("[AutoEMC] OWNERSHIP-RELEASED item=" + itemId
                + " ours=" + ourLastValue
                + " live=" + liveValue
                + " ratio=" + ratioText
                + " reason=" + reason + ".");
    }

}
