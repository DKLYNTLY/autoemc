package com.dklyntly.autoemc.nbt;

import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import moze_intel.projecte.api.mapper.EMCMapper;
import moze_intel.projecte.api.mapper.IEMCMapper;
import moze_intel.projecte.api.mapper.collector.IMappingCollector;
import moze_intel.projecte.api.nss.NSSItem;
import moze_intel.projecte.api.nss.NormalizedSimpleStack;
import net.minecraft.resources.DataPackRegistries;
import net.minecraft.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;

@EMCMapper(priority = 1000)
public final class ProjectELiveNbtMaterialSeedMapper implements IEMCMapper<NormalizedSimpleStack, Long> {
    public String getName() {
        return "AutoEMCLiveNbtMaterialSeedMapper";
    }

    public String getDescription() {
        return "Seeds supported NBT material item ids so ProjectE's live NBT processor can resolve tagged stacks on demand.";
    }

    public boolean isAvailable() {
        return AutoEMCConfig.COMMON.useNbtMaterialResolvers.get()
                && AutoEMCConfig.COMMON.useLiveNbtMaterialResolution.get();
    }

    public void addMappings(IMappingCollector<NormalizedSimpleStack, Long> mapper,
                            CommentedFileConfig config,
                            DataPackRegistries dataPackRegistries,
                            IResourceManager resourceManager) {
        if (!isAvailable()) {
            return;
        }

        // Runs inside ProjectE's own mapping: an exception here would abort ProjectE's whole
        // mapping and leave every item without EMC, so failures are contained.
        try {
            long seedValue = AutoEMCConfig.COMMON.liveNbtResolverSeedValue.get();
            for (ResourceLocation itemId : NbtMaterialResolverRegistry.seedItemIds(AutoEMCConfig.COMMON)) {
                try {
                    mapper.setValueBefore(NSSItem.createItem(itemId), Long.valueOf(seedValue));
                } catch (Throwable ignored) {
                    // Skip this item only.
                }
            }
        } catch (Throwable error) {
            com.dklyntly.autoemc.AutoEMC.LOGGER.warn("AutoEMC: live NBT seed mapper skipped", error);
        }
    }
}
