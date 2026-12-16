package com.dklyntly.autoemc.integration;

import com.dklyntly.autoemc.storage.EmcEntryKey;
import com.mojang.serialization.JsonOps;
import moze_intel.projecte.api.nss.*;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

public final class NormalizedKeys {
    private NormalizedKeys() {}
    public static String item(ItemStack stack, RegistryAccess access) { return key(NSSItem.createItem(stack), access); }
    public static String key(NormalizedSimpleStack stack, RegistryAccess access) {
        var ops = RegistryOps.create(JsonOps.INSTANCE, access);
        if (stack instanceof NSSItem item) {
            var json = NSSItem.CODEC.codec().encodeStart(ops, item).getOrThrow().getAsJsonObject();
            String key = EmcEntryKey.of(json);
            return item.representsTag() ? "@itemtag/" + key : key;
        }
        if (stack instanceof NSSFluid fluid) {
            return "@fluid/" + EmcEntryKey.canonical(NSSFluid.CODEC.codec().encodeStart(ops, fluid).getOrThrow());
        }
        if (stack instanceof NSSFake) return "@fake/" + stack;
        throw new IllegalArgumentException("Unsupported normalized stack " + stack.getClass().getName());
    }
}
