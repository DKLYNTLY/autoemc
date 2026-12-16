package com.dklyntly.autoemc.nbt;

import com.dklyntly.autoemc.config.AutoEMCConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Collections;
import java.util.Set;

public interface NbtMaterialResolver {
    String id();

    boolean isApplicable();

    boolean isEnabled(AutoEMCConfig.Common config);

    NbtMaterialResolution resolve(ItemStack stack);

    default Set<ResourceLocation> seedItemIds() {
        return Collections.emptySet();
    }

    default Set<ResourceLocation> ownedItemIds() {
        return seedItemIds();
    }

    default List<ItemStack> synthesizeStacks(ResourceLocation itemId, AutoEMCConfig.Common config) {
        return Collections.emptyList();
    }
}
