package com.dklyntly.autoemc.nbt;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.logging.AutoEMCFileLogger;
import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

public final class AvaritiaSingularityResolver implements NbtMaterialResolver {
    private static final Gson GSON = new Gson();
    private static final String ID = "avaritia_singularity";
    private static final ResourceLocation SINGULARITY_ID =
            ResourceLocation.fromNamespaceAndPath("avaritia", "singularity");

    public String id() {
        return ID;
    }

    public boolean isApplicable() {
        return true;
    }

    public boolean isEnabled(AutoEMCConfig.Common config) {
        return config.useNbtMaterialResolvers.get();
    }

    public Set<ResourceLocation> seedItemIds() {
        return Collections.singleton(SINGULARITY_ID);
    }

    public List<ItemStack> synthesizeStacks(ResourceLocation itemId, AutoEMCConfig.Common config) {
        if (!SINGULARITY_ID.equals(itemId)) {
            return Collections.emptyList();
        }

        Item item = BuiltInRegistries.ITEM.get(SINGULARITY_ID);
        if (item == null) {
            return Collections.emptyList();
        }

        Path directory = FMLPaths.CONFIGDIR.get().resolve("avaritia").resolve("singularities");
        if (!Files.isDirectory(directory)) {
            return Collections.emptyList();
        }

        List<ItemStack> stacks = new ArrayList<ItemStack>();
        try (Stream<Path> files = Files.list(directory)) {
            files.filter(path -> path.getFileName() != null
                            && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
                    .sorted()
                    .forEach(path -> synthesizeFromFile(path, item, stacks));
        } catch (IOException error) {
            AutoEMCFileLogger.warn("[AutoEMC] NBT-SYNTHESIZED resolver=" + ID
                    + " skipped after " + error.getClass().getSimpleName()
                    + " while reading " + directory + ".");
        }

        return stacks;
    }

    private static void synthesizeFromFile(Path path, Item item, List<ItemStack> stacks) {
        try (Reader reader = Files.newBufferedReader(path)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root == null || !isEnabled(root)) {
                return;
            }

            String material = materialId(path, root);
            if (material.isEmpty()) {
                return;
            }

            ItemStack stack = new ItemStack(item);
            CompoundTag tag = new CompoundTag();
            tag.putString("Id", material);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            stacks.add(stack);
        } catch (RuntimeException | IOException error) {
            AutoEMCFileLogger.warn("[AutoEMC] NBT-SYNTHESIZED resolver=" + ID
                    + " skipped " + path.getFileName()
                    + " after " + error.getClass().getSimpleName() + ".");
        }
    }

    private static boolean isEnabled(JsonObject root) {
        JsonElement enabled = root.get("enabled");
        return enabled == null || enabled.isJsonNull() || enabled.getAsBoolean();
    }

    private static String materialId(Path path, JsonObject root) {
        JsonElement nameElement = root.get("name");
        if (nameElement != null && nameElement.isJsonPrimitive()) {
            String name = nameElement.getAsString();
            String prefix = "singularity.avaritia.";
            if (name != null && name.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                String material = name.substring(prefix.length()).trim();
                if (!material.isEmpty()) {
                    return material;
                }
            }
        }

        String fileName = path.getFileName() == null ? "" : path.getFileName().toString();
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return fileName.substring(0, fileName.length() - ".json".length()).trim();
        }
        return "";
    }

    public NbtMaterialResolution resolve(ItemStack stack) {
        ResourceLocation itemId = stack == null || stack.isEmpty()
                ? null
                : BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (itemId == null || !"avaritia:singularity".equals(itemId.toString())) {
            return null;
        }

        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = customData == null ? null : customData.copyTag();
        if (tag == null || !tag.contains("Id", 8)) {
            return null;
        }

        String material = normalizeMaterial(tag.getString("Id"));
        if (material.isEmpty()) {
            return null;
        }

        return new NbtMaterialResolution(material, multiplier(configMultipliers()));
    }

    private static String normalizeMaterial(String raw) {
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

    private static double multiplier(List<? extends String> entries) {
        for (String entry : entries) {
            int separator = entry == null ? -1 : entry.indexOf('=');
            if (separator <= 0 || separator >= entry.length() - 1) {
                continue;
            }

            String key = entry.substring(0, separator).trim().toLowerCase(Locale.ROOT);
            if (!ID.equals(key)) {
                continue;
            }

            try {
                return Double.parseDouble(entry.substring(separator + 1).trim());
            } catch (NumberFormatException ignored) {
                AutoEMC.LOGGER.warn("AutoEMC: ignored invalid NBT material multiplier '{}'.", entry);
                return 512.0;
            }
        }

        return 512.0;
    }

    private static List<? extends String> configMultipliers() {
        return AutoEMCConfig.COMMON.nbtMaterialMultipliers.get();
    }
}
