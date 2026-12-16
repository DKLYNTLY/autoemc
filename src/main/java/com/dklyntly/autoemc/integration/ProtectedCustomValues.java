package com.dklyntly.autoemc.integration;
import com.dklyntly.autoemc.storage.EmcEntryKey;
import com.mojang.serialization.JsonOps;
import moze_intel.projecte.api.nss.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryOps;
import java.util.*;

/** Expand manual tag assignments, including explicit zero, before generating individual entries. */
public final class ProtectedCustomValues {
    private ProtectedCustomValues() {}
    public static Map<String, Long> expand(Map<String, Long> custom, Map<String, Long> owned, RegistryAccess access) {
        Map<String, Long> protectedValues = new HashMap<>();
        custom.forEach((key, value) -> {
            if (Objects.equals(owned.get(key), value)) return;
            NSSItem item = NSSItem.CODEC.codec().parse(RegistryOps.create(JsonOps.INSTANCE, access), EmcEntryKey.identity(key)).getOrThrow();
            item.forSelfAndEachElement(member -> {
                if (member instanceof NSSItem nss && !nss.representsTag()) protectedValues.put(NormalizedKeys.key(nss, access), value);
            });
        });
        return protectedValues;
    }
}
