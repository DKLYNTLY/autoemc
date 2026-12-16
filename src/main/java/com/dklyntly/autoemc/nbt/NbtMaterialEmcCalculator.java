package com.dklyntly.autoemc.nbt;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.config.AutoEMCConfig;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class NbtMaterialEmcCalculator {
    private NbtMaterialEmcCalculator() {
    }

    public static Long valueFor(NbtMaterialResolution resolution, AutoEMCConfig.Common config) {
        if (resolution == null) {
            return null;
        }

        Long materialValue = parseLongMap(config.tagFallbackMaterials.get())
                .get(normalizeMaterialName(resolution.material()));
        if (materialValue == null || materialValue.longValue() <= 0L) {
            return null;
        }

        return Math.max(config.minimumEmc.get(),
                Math.round(materialValue.longValue() * resolution.multiplier()));
    }

    private static String normalizeMaterialName(String raw) {
        String value = raw == null ? "" : raw.toLowerCase(Locale.ROOT).trim();
        int colon = value.indexOf(':');
        if (colon >= 0 && colon < value.length() - 1) {
            value = value.substring(colon + 1);
        }
        int slash = value.lastIndexOf('/');
        if (slash >= 0 && slash < value.length() - 1) {
            value = value.substring(slash + 1);
        }
        if (value.startsWith("raw_")) {
            value = value.substring("raw_".length());
        }
        return value;
    }

    private static Map<String, Long> parseLongMap(List<? extends String> entries) {
        Map<String, Long> map = new HashMap<String, Long>();
        for (String entry : entries) {
            int separator = entry == null ? -1 : entry.indexOf('=');
            if (separator <= 0 || separator >= entry.length() - 1) {
                continue;
            }

            String key = entry.substring(0, separator).trim().toLowerCase(Locale.ROOT);
            try {
                map.put(key, Long.valueOf(Long.parseLong(entry.substring(separator + 1).trim())));
            } catch (NumberFormatException ignored) {
                AutoEMC.LOGGER.warn("AutoEMC: ignored invalid material value '{}'.", entry);
            }
        }
        return map;
    }
}
