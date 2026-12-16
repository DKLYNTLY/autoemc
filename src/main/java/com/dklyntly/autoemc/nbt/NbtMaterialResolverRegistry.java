package com.dklyntly.autoemc.nbt;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.logging.AutoEMCFileLogger;
import com.dklyntly.autoemc.config.AutoEMCConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.ServiceLoader;

public final class NbtMaterialResolverRegistry {
    private static final List<NbtMaterialResolver> RESOLVERS = loadResolvers();

    private NbtMaterialResolverRegistry() {
    }

    private static List<NbtMaterialResolver> loadResolvers() {
        List<NbtMaterialResolver> result = new ArrayList<NbtMaterialResolver>(Arrays.<NbtMaterialResolver>asList(
                new AvaritiaSingularityResolver(), new RoostChickenResolver()));
        try {
            for (NbtMaterialResolver resolver : ServiceLoader.load(NbtMaterialResolver.class)) {
                boolean duplicate = false;
                for (NbtMaterialResolver existing : result) {
                    if (existing.id().equals(resolver.id())) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    result.add(resolver);
                }
            }
        } catch (RuntimeException error) {
            AutoEMC.LOGGER.warn("AutoEMC: could not load an external NBT EMC resolver.", error);
        }
        return result;
    }

    public static NbtMaterialResolution resolve(ItemStack stack, AutoEMCConfig.Common config) {
        return resolve(stack, config, true);
    }

    public static NbtMaterialResolution resolve(ItemStack stack, AutoEMCConfig.Common config, boolean logMatches) {
        if (!config.useNbtMaterialResolvers.get()) {
            return null;
        }

        for (NbtMaterialResolver resolver : RESOLVERS) {
            if (!resolver.isApplicable() || !resolver.isEnabled(config)) {
                continue;
            }

            try {
                NbtMaterialResolution resolution = resolver.resolve(stack);
                if (resolution != null) {
                    if (logMatches) {
                        AutoEMCFileLogger.info("[AutoEMC] NBT material resolver " + resolver.id()
                                + " matched " + BuiltInRegistries.ITEM.getKey(stack.getItem())
                                + " as " + resolution.material() + ".");
                    }
                    return resolution;
                }
            } catch (RuntimeException error) {
                AutoEMC.LOGGER.warn("AutoEMC: NBT material resolver {} failed.", resolver.id(), error);
                AutoEMCFileLogger.warn("NBT material resolver " + resolver.id()
                        + " failed after " + error.getClass().getSimpleName() + ".");
            }
        }

        return null;
    }

    public static List<ResourceLocation> seedItemIds(AutoEMCConfig.Common config) {
        List<ResourceLocation> result = new ArrayList<ResourceLocation>();
        if (!config.useNbtMaterialResolvers.get()) {
            return result;
        }

        for (NbtMaterialResolver resolver : RESOLVERS) {
            if (!resolver.isApplicable() || !resolver.isEnabled(config)) {
                continue;
            }
            result.addAll(resolver.seedItemIds());
        }
        return result;
    }

    public static Set<ResourceLocation> ownedItemIds(AutoEMCConfig.Common config) {
        Set<ResourceLocation> result = new HashSet<ResourceLocation>();
        if (!config.useNbtMaterialResolvers.get()) {
            return result;
        }

        for (NbtMaterialResolver resolver : RESOLVERS) {
            if (!resolver.isApplicable() || !resolver.isEnabled(config)) {
                continue;
            }
            result.addAll(resolver.ownedItemIds());
        }
        return result;
    }

    public static List<ItemStack> synthesizeStacks(ResourceLocation itemId, AutoEMCConfig.Common config) {
        List<ItemStack> result = new ArrayList<ItemStack>();
        if (!config.useNbtMaterialResolvers.get() || itemId == null) {
            return result;
        }

        for (NbtMaterialResolver resolver : RESOLVERS) {
            if (!resolver.isApplicable() || !resolver.isEnabled(config)) {
                continue;
            }

            try {
                List<ItemStack> stacks = resolver.synthesizeStacks(itemId, config);
                if (stacks == null || stacks.isEmpty()) {
                    continue;
                }
                result.addAll(stacks);
                AutoEMCFileLogger.info("[AutoEMC] NBT-SYNTHESIZED resolver="
                        + resolver.id() + " item=" + itemId + " count=" + stacks.size() + ".");
            } catch (RuntimeException error) {
                AutoEMC.LOGGER.warn("AutoEMC: NBT material resolver {} could not synthesize stacks.",
                        resolver.id(), error);
                AutoEMCFileLogger.warn("NBT material resolver " + resolver.id()
                        + " could not synthesize stacks after " + error.getClass().getSimpleName() + ".");
            }
        }

        return result;
    }
}
