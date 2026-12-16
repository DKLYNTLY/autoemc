package com.dklyntly.autoemc.integration;

import java.util.Map;

/**
 * Bundled ProjectE Integration addons whose target mod now ships its own ProjectE mapper. The native mapper runs
 * inside ProjectE, so AutoEMC sees its values as live EMC; running the bundled copy as well only duplicates or
 * contradicts them.
 */
final class NativeProjectESupport {
    /** Bundled addon class-name prefix to the native mapper class that replaces it. */
    private static final Map<String, String> NATIVE = Map.of(
            // Ice and Fire CE 2.0 ships this mapper; PEI issues #176 and #151 report all EMC wiped with both present.
            "com.tagnumelite.projecteintegration.addons.IceAndFireCEAddon",
            "com.iafenvoy.iceandfire.compat.ProjectEDragonForgeMapper");

    private NativeProjectESupport() {}

    /** Returns the native mapper class when it is present, or null when the bundled addon should run. */
    static String nativeMapperFor(String bundledClassName) {
        for (var entry : NATIVE.entrySet()) {
            if (!bundledClassName.startsWith(entry.getKey())) continue;
            try {
                Class.forName(entry.getValue(), false, NativeProjectESupport.class.getClassLoader());
                return entry.getValue();
            } catch (ClassNotFoundException | LinkageError absent) {
                try {
                    Class.forName(entry.getValue(), false, Thread.currentThread().getContextClassLoader());
                    return entry.getValue();
                } catch (ClassNotFoundException | LinkageError stillAbsent) {
                    return null;
                }
            }
        }
        return null;
    }
}
