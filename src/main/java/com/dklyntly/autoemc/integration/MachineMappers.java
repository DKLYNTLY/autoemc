package com.dklyntly.autoemc.integration;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.dklyntly.autoemc.core.MachineRecipeReader;
import com.dklyntly.autoemc.core.MachineRecipeSpecs;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import moze_intel.projecte.api.nss.NSSFluid;
import moze_intel.projecte.api.nss.NSSItem;
import moze_intel.projecte.api.nss.NormalizedSimpleStack;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.ModList;

import java.util.*;

/**
 * AutoEMC's own machine mappers. Each recipe is encoded with its own serializer codec and read by
 * {@link MachineRecipeReader} using the layout in {@link MachineRecipeSpecs}, so no target mod is needed at compile
 * time and a changed recipe class cannot break loading. Recipes a bundled ProjectE Integration mapper already
 * claimed are skipped. Each recipe is captured in its own transaction: a recipe that cannot be read contributes
 * nothing here and goes back to the generic reader, and the rest still map.
 */
public final class MachineMappers {
    private MachineMappers() {}

    public static void collect(MinecraftServer server, IntegrationBridge.Capture capture, Set<String> handled,
                               Map<String, String> coverage, boolean companionInstalled) {
        if (!AutoEMCConfig.COMMON.useAutoEmcMachineMappers.get()) {
            coverage.put("autoemc_machine", "disabled by useAutoEmcMachineMappers");
            return;
        }
        Map<String, int[]> counts = new TreeMap<>();
        Set<Fluid> fluids = new LinkedHashSet<>();
        var ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess());
        List<RecipeHolder<?>> recipes = server.getRecipeManager().getRecipes().stream()
                .sorted(Comparator.comparing(holder -> holder.id().toString())).toList();
        for (RecipeHolder<?> holder : recipes) {
            String id = holder.id().toString();
            if (handled.contains(id)) continue;
            String type = typeId(holder.value());
            if (type == null) continue;
            if (MachineRecipeSpecs.isItemGenerating(type) && AutoEMCConfig.COMMON.skipItemGeneratingRecipeTypes.get()) {
                handled.add(id);
                counts.computeIfAbsent("skipped item-generating", k -> new int[2])[0]++;
                continue;
            }
            MachineRecipeSpecs.Spec spec = MachineRecipeSpecs.find(type);
            if (spec == null) continue;
            if (spec.overlapsProjectEIntegration() && companionInstalled) continue;
            if (!spec.requiredMods().stream().allMatch(mod -> ModList.get().isLoaded(mod))) continue;
            if (ignored(id)) continue;
            // From here this mapper owns the recipe, so the generic reader never prices it a second way.
            handled.add(id);
            int[] tally = counts.computeIfAbsent(spec.id(), k -> new int[2]);
            String failure;
            try {
                failure = map(server, ops, holder, spec, capture, fluids);
            } catch (RuntimeException | LinkageError error) {
                failure = error.toString();
            }
            if (failure == null) {
                tally[0]++;
            } else {
                tally[1]++;
                // Give the recipe back to the generic reader, which may still read an item-only part of it.
                handled.remove(id);
                AutoEMC.LOGGER.debug("AutoEMC machine mapper {} skipped {} ({}): {}", spec.id(), id, type, failure);
            }
        }
        int buckets = bucketConversions(server, capture, fluids);
        if (buckets > 0) coverage.put("autoemc_machine/fluid_buckets", "fluids priced from their bucket=" + buckets);
        counts.forEach((name, tally) -> coverage.put("autoemc_machine/" + name,
                "mapped=" + tally[0] + ", skipped/failed=" + tally[1]));
    }

    private static String map(MinecraftServer server, RegistryOps<JsonElement> ops, RecipeHolder<?> holder,
                              MachineRecipeSpecs.Spec spec, IntegrationBridge.Capture capture, Set<Fluid> fluids) {
        JsonObject json = encode(holder.value(), ops);
        if (json == null) return "recipe could not be encoded";
        MachineRecipeReader.Parsed parsed = MachineRecipeReader.read(json, spec.layout());
        if (parsed == null) return "nothing readable";
        if (parsed.usesChemicals()) return "uses Mekanism chemicals";
        MachineRecipeReader.Stack main = parsed.mainOutput();
        if (main == null) return "no guaranteed output";
        if (main.amount > Integer.MAX_VALUE) return "output amount too large";
        NormalizedSimpleStack output = node(main, true, ops, fluids);
        if (output == null) return "unknown output " + main.id;

        IntegrationBridge.Capture transaction = new IntegrationBridge.Capture(server);
        Object2IntMap<NormalizedSimpleStack> inputs = new Object2IntOpenHashMap<>();
        for (MachineRecipeReader.Slot slot : parsed.inputs) {
            List<MachineRecipeReader.Stack> consumed = new ArrayList<>();
            for (MachineRecipeReader.Stack stack : slot.alternatives) if (stack.chance > 0) consumed.add(stack);
            if (consumed.isEmpty()) continue;
            long amount = consumed.get(0).amount;
            boolean sameAmount = consumed.stream().allMatch(stack -> stack.amount == amount);
            if (amount > Integer.MAX_VALUE) return "input amount too large";
            NormalizedSimpleStack input;
            if (consumed.size() == 1 || !sameAmount) {
                input = node(consumed.get(0), false, ops, fluids);
                if (input == null) return "unknown input " + consumed.get(0).id;
            } else {
                Object2IntMap<NormalizedSimpleStack> alternatives = new Object2IntOpenHashMap<>();
                for (MachineRecipeReader.Stack stack : consumed) {
                    NormalizedSimpleStack alternative = node(stack, false, ops, fluids);
                    if (alternative != null) alternatives.put(alternative, 1);
                }
                if (alternatives.isEmpty()) return "no known alternative for " + consumed.get(0).id;
                input = alternatives.size() == 1 ? alternatives.keySet().iterator().next()
                        : transaction.getOrCreateFakeGroup(alternatives, true, false).dummy();
            }
            inputs.mergeInt(input, (int) amount, Math::addExact);
        }
        if (inputs.isEmpty()) return "no consumed inputs";
        if (inputs.size() == 1 && inputs.containsKey(output)) return "output equals its only input";
        transaction.addConversion((int) main.amount, output, inputs);
        capture.append(transaction, "autoemc_machine/" + spec.id() + "/" + holder.id());
        return null;
    }

    /**
     * Item, item tag, fluid or fluid tag node. Outputs never use tags: a tag output becomes its first member. Recipe
     * JSON does not always say whether an id is an item or a fluid, so an id missing from one registry is looked up
     * in the other. Stacks with data components become component-specific nodes.
     */
    private static NormalizedSimpleStack node(MachineRecipeReader.Stack stack, boolean output, RegistryOps<JsonElement> ops,
                                              Set<Fluid> fluids) {
        ResourceLocation location = ResourceLocation.tryParse(stack.id);
        if (location == null) return null;
        boolean fluidFirst = stack.kind == MachineRecipeReader.Kind.FLUID || stack.kind == MachineRecipeReader.Kind.FLUID_TAG;
        boolean tag = stack.tag();
        if (stack.chemical()) return null;
        NormalizedSimpleStack first = fluidFirst ? fluidNode(location, tag, fluids) : itemNode(location, tag, output, stack, ops);
        if (first != null || (stack.components && !fluidFirst)) return first;
        return fluidFirst ? itemNode(location, tag, output, stack, ops) : fluidNode(location, tag, fluids);
    }

    private static NormalizedSimpleStack itemNode(ResourceLocation location, boolean tag, boolean output,
                                                  MachineRecipeReader.Stack stack, RegistryOps<JsonElement> ops) {
        Item item;
        if (tag) {
            var members = BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, location));
            if (members.isEmpty() || members.get().size() == 0) return null;
            if (!output && !stack.components) return NSSItem.createTag(location);
            item = members.get().get(0).value();
        } else {
            item = BuiltInRegistries.ITEM.getOptional(location).orElse(null);
        }
        if (item == null || item == Items.AIR) return null;
        if (!stack.components) return NSSItem.createItem(item);
        if (stack.componentsJson == null) return null;
        var patch = DataComponentPatch.CODEC.parse(ops, stack.componentsJson).result().orElse(null);
        return patch == null ? null : NSSItem.createItem(item, patch);
    }

    private static NormalizedSimpleStack fluidNode(ResourceLocation location, boolean tag, Set<Fluid> fluids) {
        Fluid fluid = null;
        if (tag) {
            var members = BuiltInRegistries.FLUID.getTag(TagKey.create(Registries.FLUID, location));
            if (members.isEmpty() || members.get().size() == 0) return null;
            // Prefer a source fluid, the one a bucket holds.
            for (var holder : members.get()) {
                if (holder.value().isSource(holder.value().defaultFluidState())) { fluid = holder.value(); break; }
            }
            if (fluid == null) fluid = members.get().get(0).value();
        } else {
            fluid = BuiltInRegistries.FLUID.getOptional(location).orElse(null);
        }
        if (fluid == null || fluid == Fluids.EMPTY) return null;
        fluids.add(fluid);
        return NSSFluid.createFluid(fluid);
    }

    /**
     * 1000 mB of a fluid is worth its filled bucket minus the empty bucket. Most modded fluids have no EMC of their
     * own, so without this every recipe that uses one would fail to price.
     */
    private static int bucketConversions(MinecraftServer server, IntegrationBridge.Capture capture, Set<Fluid> fluids) {
        int added = 0;
        for (Fluid fluid : fluids) {
            try {
                Item bucket = fluid.getBucket();
                if (bucket == null || bucket == Items.AIR || bucket == Items.BUCKET) continue;
                IntegrationBridge.Capture transaction = new IntegrationBridge.Capture(server);
                Object2IntMap<NormalizedSimpleStack> inputs = new Object2IntOpenHashMap<>();
                inputs.put(NSSItem.createItem(bucket), 1);
                inputs.put(NSSItem.createItem(Items.BUCKET), -1);
                transaction.addConversion(1000, NSSFluid.createFluid(fluid), inputs);
                capture.append(transaction, "autoemc_machine/fluid_bucket/" + BuiltInRegistries.FLUID.getKey(fluid));
                added++;
            } catch (RuntimeException | LinkageError error) {
                AutoEMC.LOGGER.debug("AutoEMC: no bucket conversion for fluid {}: {}", fluid, error.toString());
            }
        }
        return added;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static JsonObject encode(Recipe<?> recipe, RegistryOps<JsonElement> ops) {
        try {
            var codec = ((Recipe) recipe).getSerializer().codec().codec();
            JsonElement json = (JsonElement) codec.encodeStart(ops, recipe).result().orElse(null);
            return json != null && json.isJsonObject() ? json.getAsJsonObject() : null;
        } catch (RuntimeException | LinkageError error) {
            return null;
        }
    }

    private static String typeId(Recipe<?> recipe) {
        try {
            ResourceLocation key = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
            return key == null ? null : key.toString();
        } catch (RuntimeException | LinkageError error) {
            return null;
        }
    }

    private static boolean ignored(String id) {
        return AutoEMCConfig.COMMON.ignoredRecipePatterns.get().stream().anyMatch(pattern ->
                id.matches(java.util.regex.Pattern.quote(pattern).replace("*", "\\E.*\\Q")));
    }
}
