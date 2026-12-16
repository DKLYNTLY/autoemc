package com.dklyntly.autoemc.scanner;

import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.dklyntly.autoemc.integration.IntegrationArchive;
import com.dklyntly.autoemc.storage.*;
import com.google.gson.Gson;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class ScanFingerprint {
    private ScanFingerprint() {}
    static String of(MinecraftServer server, int solver, com.dklyntly.autoemc.integration.IntegrationBridge.Batch integration) {
        try {
            TreeMap<String, String> parts = new TreeMap<>();
            parts.put("solver", Integer.toString(solver)); parts.put("integration", IntegrationArchive.SHA256);
            Gson gson = new Gson();
            for (var field : AutoEMCConfig.Common.class.getFields()) {
                Object value = field.get(AutoEMCConfig.COMMON);
                if (value instanceof ModConfigSpec.ConfigValue<?> config) parts.put("config/" + field.getName(), gson.toJson(config.get()));
            }
            ModList.get().getMods().forEach(mod -> parts.put("mod/" + mod.getModId(), mod.getVersion().toString()));
            BuiltInRegistries.ITEM.keySet().forEach(id -> parts.put("item/" + id, ""));
            BuiltInRegistries.ITEM.getTags().forEach(pair -> {
                TreeSet<String> members = new TreeSet<>();
                pair.getSecond().forEach(holder -> members.add(BuiltInRegistries.ITEM.getKey(holder.value()).toString()));
                parts.put("tag/" + pair.getFirst().location(), gson.toJson(members));
            });
            BuiltInRegistries.FLUID.getTags().forEach(pair -> {
                TreeSet<String> members = new TreeSet<>();
                pair.getSecond().forEach(holder -> members.add(BuiltInRegistries.FLUID.getKey(holder.value()).toString()));
                parts.put("fluidtag/" + pair.getFirst().location(), gson.toJson(members));
            });
            for (var nativeItem : com.dklyntly.autoemc.integration.GeneratedEmcIsolation.nativeItems()) {
                String key = com.dklyntly.autoemc.integration.NormalizedKeys.key(nativeItem.toNSS(), server.registryAccess());
                parts.put("nativeEmc/" + key, Long.toString(moze_intel.projecte.emc.EMCMappingHandler.getStoredEmcValue(nativeItem)));
            }
            var projectEConfig = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("ProjectE");
            for (String name : List.of("common.toml", "server.toml", "mapping.toml")) {
                var file = projectEConfig.resolve(name);
                if (java.nio.file.Files.exists(file)) parts.put("projectEConfig/" + name,
                        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(file))));
            }
            for (var holder : server.getRecipeManager().getRecipes()) {
                try {
                    parts.put("recipe/" + holder.id(), RecipeFingerprint.of(holder.value(), server.registryAccess()));
                } catch (RuntimeException failure) {
                    throw new IllegalStateException("Unable to fingerprint recipe " + holder.id(), failure);
                }
            }
            Map<String, Long> owned = CustomEmcFileWriter.readGeneratedValues();
            CustomEmcFileWriter.readCustomValues().forEach((id, value) -> {
                if (!Objects.equals(owned.get(id), value)) parts.put("custom/" + id, value.toString());
            });
            // Datapack resources also cover mod-specific recipes outside RecipeManager.
            Set<String> prefixes = Set.of("recipe", "recipes", "pe_custom_conversions", "tags", "custom_machinery", "machines", "kubejs");
            for (String prefix : prefixes) {
                for (var entry : server.getResourceManager().listResourceStacks(prefix, id -> id.getPath().endsWith(".json")).entrySet()) {
                    MessageDigest resourceHash = MessageDigest.getInstance("SHA-256");
                    for (var resource : entry.getValue()) {
                        try (var stream = resource.open()) { resourceHash.update(stream.readAllBytes()); }
                    }
                    parts.put("resource/" + entry.getKey(), HexFormat.of().formatHex(resourceHash.digest()));
                }
            }
            TreeSet<String> normalizedGraph = new TreeSet<>();
            for (var conversion : integration.conversions()) {
                TreeMap<String, Integer> inputs = new TreeMap<>();
                conversion.inputs.forEach(input -> inputs.merge(input.id, input.count, Math::addExact));
                normalizedGraph.add(conversion.phase + "/" + conversion.output + "/" + conversion.outputCount
                        + "/" + conversion.fixedValue + "/" + gson.toJson(inputs));
            }
            parts.put("normalizedGraph", gson.toJson(normalizedGraph));
            parts.put("rejectedIntegrationOutputs", gson.toJson(new TreeSet<>(integration.rejectedOutputs())));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(gson.toJson(parts).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException("Cannot fingerprint loaded EMC inputs; refusing an unsafe scan", e); }
    }
}
