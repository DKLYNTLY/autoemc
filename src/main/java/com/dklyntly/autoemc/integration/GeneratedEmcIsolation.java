package com.dklyntly.autoemc.integration;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.storage.CustomEmcFileWriter;
import com.mojang.serialization.JsonOps;
import it.unimi.dsi.fastutil.objects.*;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.event.EMCRemapEvent;
import moze_intel.projecte.api.mapper.*;
import moze_intel.projecte.api.mapper.collector.IMappingCollector;
import moze_intel.projecte.api.nss.*;
import moze_intel.projecte.api.proxy.IEMCProxy;
import moze_intel.projecte.config.CustomEMCParser;
import moze_intel.projecte.config.MappingConfig;
import moze_intel.projecte.emc.EMCMappingHandler;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import java.util.*;

/** Own custom entries must not become inputs to ProjectE's native mapping graph. */
@EMCMapper(priority = Integer.MAX_VALUE)
@EventBusSubscriber(modid = AutoEMC.MODID)
public final class GeneratedEmcIsolation implements IEMCMapper<NormalizedSimpleStack, Long> {
    private static Set<ItemInfo> nativeItems = Set.of();
    private static boolean applying;
    private static boolean collected;
    private static boolean ready;
    private static CustomEMCParser.CustomEMCFile unfiltered;

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() != null && ready) return;
        var config = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
        var cache = config.resolve("ProjectE/pregenerated_emc.json");
        if (!java.nio.file.Files.exists(cache)) return;
        Map<String, Long> owned = CustomEmcFileWriter.readGeneratedValues();
        Map<String, Long> custom = CustomEmcFileWriter.readCustomValues();
        if (owned.entrySet().stream().noneMatch(entry -> Objects.equals(custom.get(entry.getKey()), entry.getValue()))) return;
        try {
            java.nio.file.Files.move(cache, config.resolve("ProjectE/pregenerated_emc.autoemc-stale.json"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException error) {
            ready = false;
            throw new IllegalStateException("Cannot isolate AutoEMC entries from ProjectE's pregenerated cache", error);
        }
    }

    @Override public String getName() { return "AutoEMC Value Isolation"; }
    @Override public String getTranslationKey() { return ""; }
    @Override public String getDescription() { return "Calculate external values before applying AutoEMC-owned estimates."; }
    @Override public void addMappings(IMappingCollector<NormalizedSimpleStack, Long> collector,
            ReloadableServerResources resources, RegistryAccess access, ResourceManager manager) {
        ready = false; collected = false; nativeItems = Set.of();
        // This runs inside ProjectE's own mapping. Any exception here would abort ProjectE's
        // whole mapping and leave every item with 0 EMC (seen with IceAndFire CE beta.17+ on
        // ATM10), so every failure is contained and the parser is left untouched.
        try {
            collected = true;
            Map<String, Long> owned = CustomEmcFileWriter.readGeneratedValues();
            if (owned.isEmpty()) return;
            CustomEMCParser.CustomEMCFile current = CustomEMCParser.currentEntries;
            if (current == null || current.entries() == null) return;
            Object2LongSortedMap<NSSItem> filtered = new Object2LongAVLTreeMap<>(Comparator.comparing(Object::toString));
            int skipped = 0;
            for (var entry : current.entries().object2LongEntrySet()) {
                NSSItem item = entry.getKey();
                long value = entry.getLongValue();
                String key;
                try {
                    key = NormalizedKeys.key(item, access);
                } catch (Throwable error) {
                    key = null;
                }
                // Entries we cannot read are kept, never dropped: they belong to the player or another mod.
                if (key == null || !Objects.equals(owned.get(key), value)) filtered.put(item, value);
                else skipped++;
            }
            if (skipped == 0) return;
            unfiltered = current;
            CustomEMCParser.currentEntries = new CustomEMCParser.CustomEMCFile(filtered, current.comment());
        } catch (Throwable error) {
            restoreParser();
            AutoEMC.LOGGER.warn("AutoEMC: value isolation skipped because ProjectE's custom entries could not be read; "
                    + "ProjectE mapping continues normally", error);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mapped(EMCRemapEvent event) {
        if (applying) return;
        if (!collected) {
            // A native-only pregenerated cache is safe; an uncollected map with owned entries is not.
            if (!MappingConfig.usePregenerated() || !CustomEmcFileWriter.readGeneratedValues().isEmpty()) return;
        }
        restoreParser();
        try {
            applyOwnedEstimates();
        } catch (Throwable error) {
            // Never let AutoEMC break ProjectE's remap; ProjectE's own values stay in place.
            AutoEMC.LOGGER.warn("AutoEMC: could not re-apply generated values after ProjectE mapping", error);
        }
    }

    private static void applyOwnedEstimates() {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        collected = false;
        Set<ItemInfo> mapped = Set.copyOf(EMCMappingHandler.getMappedItems());
        // updateEmcValues replaces ProjectE's whole table. If ProjectE has (almost) nothing mapped
        // right now, replacing it would leave only AutoEMC's entries, so do nothing instead.
        if (mapped.size() < 32) {
            AutoEMC.LOGGER.warn("AutoEMC: ProjectE reports only {} mapped items; not touching its EMC table", mapped.size());
            return;
        }
        nativeItems = mapped;
        Map<String, Long> custom = CustomEmcFileWriter.readCustomValues();
        Map<String, Long> owned = CustomEmcFileWriter.readGeneratedValues();
        Map<String, Long> protectedCustom = ProtectedCustomValues.expand(custom, owned, server.registryAccess());
        Object2LongMap<ItemInfo> additions = new Object2LongOpenHashMap<>();
        // updateEmcValues replaces the complete table; copy all native stored values before adding estimates.
        for (ItemInfo nativeItem : nativeItems) additions.put(nativeItem, EMCMappingHandler.getStoredEmcValue(nativeItem));
        for (var entry : owned.entrySet()) {
            if (!Objects.equals(custom.get(entry.getKey()), entry.getValue()) || protectedCustom.containsKey(entry.getKey())) continue;
            try {
            var parsed = NSSItem.CODEC.codec().parse(RegistryOps.create(JsonOps.INSTANCE, server.registryAccess()),
                    com.dklyntly.autoemc.storage.EmcEntryKey.identity(entry.getKey()));
            NSSItem item = parsed.result().orElse(null);
            if (item == null || item.representsTag()) continue;
            ItemInfo info = ItemInfo.fromNSS(item);
            if (IEMCProxy.INSTANCE.getValue(info) <= 0 && entry.getValue() > 0) additions.put(info, entry.getValue().longValue());
            } catch (Throwable error) {
                AutoEMC.LOGGER.debug("AutoEMC: skipped unreadable generated entry {}", entry.getKey(), error);
            }
        }
        try {
            applying = true;
            if (additions.size() > nativeItems.size()) EMCMappingHandler.updateEmcValues(additions);
            ready = true;
        } finally { applying = false; }
    }

    public static boolean ready() { return ready; }
    public static Set<ItemInfo> nativeItems() { return nativeItems; }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterDatapackSync(OnDatapackSyncEvent event) { restoreParser(); }
    private static void restoreParser() {
        if (unfiltered != null) { CustomEMCParser.currentEntries = unfiltered; unfiltered = null; }
    }
    public static boolean nativeValue(ItemStack stack) { return nativeValue(ItemInfo.fromStack(stack)); }
    public static boolean nativeValue(ItemInfo info) {
        return nativeItems.contains(info) || nativeItems.contains(ItemInfo.fromItem(info.getItem()));
    }
    public static void clear() { restoreParser(); nativeItems = Set.of(); ready = false; collected = false; applying = false; }
}
