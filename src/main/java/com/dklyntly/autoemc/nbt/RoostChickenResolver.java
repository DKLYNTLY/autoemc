package com.dklyntly.autoemc.nbt;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.config.AutoEMCConfig;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.List;
import java.util.Locale;

/** Conservative resolver for Roost-style chickens whose economic material is in the id or custom data. */
public final class RoostChickenResolver implements NbtMaterialResolver {
    private static final String ID = "roost_chicken";

    public String id() {
        return ID;
    }

    public boolean isApplicable() {
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            if (isRoostChicken(id)) {
                return true;
            }
        }
        return false;
    }

    public boolean isEnabled(AutoEMCConfig.Common config) {
        return config.useNbtMaterialResolvers.get();
    }

    public NbtMaterialResolution resolve(ItemStack stack) {
        ResourceLocation itemId = stack == null || stack.isEmpty()
                ? null : BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!isRoostChicken(itemId)) {
            return null;
        }

        String material = materialFromCustomData(stack);
        if (material.isEmpty()) {
            material = materialFromPath(itemId.getPath());
        }
        if (material.isEmpty() || "chicken".equals(material)) {
            return null;
        }
        return new NbtMaterialResolution(material, multiplier(AutoEMCConfig.COMMON.nbtMaterialMultipliers.get()));
    }

    private static boolean isRoostChicken(ResourceLocation id) {
        if (id == null) {
            return false;
        }
        String namespace = id.getNamespace().toLowerCase(Locale.ROOT);
        return (namespace.contains("roost") || namespace.contains("chicken"))
                && id.getPath().toLowerCase(Locale.ROOT).contains("chicken");
    }

    private static String materialFromCustomData(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? null : data.copyTag();
        if (tag == null) {
            return "";
        }
        String[] keys = {"product", "Product", "resource", "Resource", "material", "Material", "type", "Type"};
        for (String key : keys) {
            if (tag.contains(key, 8)) {
                return normalize(tag.getString(key));
            }
        }
        return "";
    }

    private static String materialFromPath(String path) {
        String value = normalize(path);
        value = value.replace("roost_", "").replace("_roost", "")
                .replace("chicken_", "").replace("_chicken", "");
        return value;
    }

    private static String normalize(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        int colon = value.indexOf(':');
        if (colon >= 0 && colon < value.length() - 1) {
            value = value.substring(colon + 1);
        }
        int slash = value.lastIndexOf('/');
        return slash >= 0 && slash < value.length() - 1 ? value.substring(slash + 1) : value;
    }

    private static double multiplier(List<? extends String> entries) {
        for (String entry : entries) {
            int separator = entry == null ? -1 : entry.indexOf('=');
            if (separator <= 0 || !ID.equalsIgnoreCase(entry.substring(0, separator).trim())) {
                continue;
            }
            try {
                return Double.parseDouble(entry.substring(separator + 1).trim());
            } catch (NumberFormatException ignored) {
                AutoEMC.LOGGER.warn("AutoEMC: ignored invalid Roost chicken multiplier '{}'.", entry);
            }
        }
        return 64.0D;
    }
}
