package com.dklyntly.autoemc.nbt;

import com.dklyntly.autoemc.config.AutoEMCConfig;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.nbt.INBTProcessor;
import moze_intel.projecte.api.nbt.NBTProcessor;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.util.ResourceLocation;

@NBTProcessor(priority = 1000)
public final class ProjectELiveNbtMaterialProcessor implements INBTProcessor {
    public String getName() {
        return "AutoEMCLiveNbtMaterialProcessor";
    }

    public String getDescription() {
        return "Resolves supported material-tagged NBT stacks, such as Avaritia singularities, when ProjectE asks for their EMC.";
    }

    public boolean isAvailable() {
        return AutoEMCConfig.COMMON.useNbtMaterialResolvers.get()
                && AutoEMCConfig.COMMON.useLiveNbtMaterialResolution.get();
    }

    public boolean hasPersistentNBT() {
        return true;
    }

    public boolean usePersistentNBT() {
        return true;
    }

    public long recalculateEMC(ItemInfo info, long currentEMC) throws ArithmeticException {
        if (!isAvailable() || info == null || !info.hasNBT()) {
            return currentEMC;
        }

        long seedValue = AutoEMCConfig.COMMON.liveNbtResolverSeedValue.get();
        if (currentEMC > seedValue) {
            return currentEMC;
        }

        ItemStack stack = info.createStack();
        if (!isSeedItem(stack)) {
            return currentEMC;
        }

        NbtMaterialResolution resolution = NbtMaterialResolverRegistry.resolve(
                stack, AutoEMCConfig.COMMON, false);
        Long value = NbtMaterialEmcCalculator.valueFor(resolution, AutoEMCConfig.COMMON);
        return value == null ? 0L : value.longValue();
    }

    public CompoundNBT getPersistentNBT(ItemInfo info) {
        if (!isAvailable() || info == null || !info.hasNBT()) {
            return null;
        }

        ItemStack stack = info.createStack();
        NbtMaterialResolution resolution = NbtMaterialResolverRegistry.resolve(
                stack, AutoEMCConfig.COMMON, false);
        return resolution == null ? null : info.getNBT();
    }

    private static boolean isSeedItem(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.getItem().getRegistryName() == null) {
            return false;
        }

        ResourceLocation itemId = stack.getItem().getRegistryName();
        return NbtMaterialResolverRegistry.seedItemIds(AutoEMCConfig.COMMON).contains(itemId);
    }
}
