package com.dklyntly.autoemc.integration;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.dklyntly.autoemc.mapper.EmcConversion;
import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import it.unimi.dsi.fastutil.objects.*;
import moze_intel.projecte.api.conversion.CustomConversionFile;
import moze_intel.projecte.api.mapper.collector.IMappingCollector;
import moze_intel.projecte.api.mapper.recipe.*;
import moze_intel.projecte.api.nss.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Capture upstream conversions rather than registering an upstream mapper with ProjectE. */
public final class IntegrationBridge {
    public record Batch(List<EmcConversion> conversions, Map<String, NormalizedSimpleStack> nodes,
                        Map<String, String> coverage, Set<String> handledRecipes, Set<String> rejectedOutputs) {}
    private IntegrationBridge() {}

    public static Batch collect(MinecraftServer server) {
        if (!AutoEMCConfig.COMMON.useMapperFramework.get())
            return new Batch(List.of(), Map.of(), Map.of("mappers", "disabled by useMapperFramework"), Set.of(), Set.of());
        boolean companion = ModList.get().isLoaded("projecteintegration");
        Capture capture = new Capture(server);
        Capture.sequence = 0;
        Map<String, String> coverage = new TreeMap<>();
        Set<String> handled = new HashSet<>();
        Set<String> rejectedOutputs = new HashSet<>();
        if (companion) {
            // ProjectE Integration's own mappers already run inside ProjectE; only AutoEMC's extra mappers run here.
            coverage.put("companion", "bundled mappers deferred to installed ProjectE Integration");
            NSSFake.setCurrentNamespace("autoemc_831");
            try { MachineMappers.collect(server, capture, handled, coverage, true); }
            finally { NSSFake.resetNamespace(); }
            coverage.forEach((name, status) -> AutoEMC.LOGGER.info("Integration coverage {}: {}", name, status));
            return new Batch(List.copyOf(capture.conversions), Map.copyOf(capture.nodes), coverage, Set.copyOf(handled), Set.of());
        }
        IntegrationArchive archive = new IntegrationArchive();
        // Namespace and mapper ids keep their 8.3.1-era names so stored ownership records stay valid.
        NSSFake.setCurrentNamespace("autoemc_831");
        try {
            for (var descriptor : archive.mappers()) {
                String className = descriptor.className();
                if (descriptor.requiredMods().stream().anyMatch(mod -> !ModList.get().isLoaded(mod))) {
                    coverage.put(className, "target mod absent"); continue;
                }
                String nativeMapper = NativeProjectESupport.nativeMapperFor(className);
                if (nativeMapper != null) {
                    // Running both copies is what wiped every EMC value in ATM10 with ProjectE Integration installed.
                    coverage.put(className, "skipped: the mod registers its own ProjectE mapper " + nativeMapper); continue;
                }
                int count = 0, failures = 0;
                try {
                    Object mapper = archive.loadClass(className).getDeclaredConstructor().newInstance();
                    if (descriptor.custom()) {
                        Method recipes = mapper.getClass().getMethod("getRecipes");
                        Method handle = mapper.getClass().getMethod("handleRecipe", IMappingCollector.class,
                                Object.class, net.minecraft.core.RegistryAccess.class, INSSFakeGroupManager.class);
                        for (Object recipe : (Iterable<?>) recipes.invoke(mapper)) {
                            Capture transaction = new Capture(server);
                            try {
                                boolean successful = (Boolean) handle.invoke(mapper, transaction, recipe, server.registryAccess(), transaction);
                                if (successful) { capture.append(transaction, className); count++; }
                                else {
                                    failures++;
                                    AutoEMC.LOGGER.warn("Skipped integration {} recipe #{}: upstream 8.4.0 mapper declined it", className, count + failures);
                                }
                            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { failures++; diagnostic(className, error); }
                        }
                    } else {
                        IRecipeTypeMapper typed = (IRecipeTypeMapper) mapper;
                        for (RecipeHolder<?> recipe : server.getRecipeManager().getRecipes().stream()
                                .sorted(Comparator.comparing(holder -> holder.id().toString())).toList()) {
                            if (handled.contains(recipe.id().toString()) || !typed.canHandle(recipe.value().getType())
                                    || ignored(recipe.id().toString())) continue;
                            // Suppress generic scanning even if the specialized mapper deliberately skips this recipe.
                            handled.add(recipe.id().toString());
                            Capture transaction = new Capture(server);
                            try {
                                if (typed.handleRecipe(transaction, recipe, server.registryAccess(), transaction)) {
                                    capture.append(transaction, className + "/" + recipe.id()); count++;
                                } else {
                                    failures++;
                                    rejectOutput(recipe, server, rejectedOutputs);
                                    AutoEMC.LOGGER.warn("Skipped integration {} recipe {}: upstream 8.4.0 mapper declined it", className, recipe.id());
                                }
                            } catch (RuntimeException | LinkageError error) {
                                failures++; rejectOutput(recipe, server, rejectedOutputs); diagnostic(className + "/" + recipe.id(), error);
                            }
                        }
                    }
                    coverage.put(className, "mapped=" + count + ", skipped/failed=" + failures);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    coverage.put(className, "unavailable: " + error.getClass().getSimpleName()); diagnostic(className, error);
                }
            }
            if (AutoEMCConfig.COMMON.useBundledProjectEMappingConversions.get() || AutoEMCConfig.COMMON.useProjectEIntegrationBaselines.get()) {
                archive.resources().forEach((path, bytes) -> {
                    if (!path.startsWith("data/") || !path.contains("/pe_custom_conversions/") || !path.endsWith(".json")) return;
                    String mod = path.split("/")[1];
                    if (!mod.equals("projecteintegration") && !ModList.get().isLoaded(mod)) return;
                    try {
                        var parsed = CustomConversionFile.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, server.registryAccess()),
                                JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)));
                        var file = parsed.resultOrPartial(message -> AutoEMC.LOGGER.warn("Integration data {}: {}", path, message)).orElseThrow();
                        var values = file.values();
                        if (AutoEMCConfig.COMMON.useProjectEIntegrationBaselines.get()) {
                            values.setValueBefore().forEach((stack, value) -> capture.setValueBefore(stack, value));
                            values.setValueAfter().forEach((stack, value) -> capture.setValueAfter(stack, value));
                        }
                        if (AutoEMCConfig.COMMON.useBundledProjectEMappingConversions.get()) {
                            values.conversions().forEach(c -> capture.customConversion(c, true));
                            file.groups().values().forEach(group -> group.conversions().forEach(c -> capture.customConversion(c, false)));
                        }
                        coverage.put(path, "loaded exact 8.4.0 data");
                    } catch (RuntimeException error) { coverage.put(path, "unavailable: " + error.getMessage()); diagnostic(path, error); }
                });
            }
            MachineMappers.collect(server, capture, handled, coverage, false);
        } finally { NSSFake.resetNamespace(); }
        coverage.forEach((name, status) -> AutoEMC.LOGGER.info("Integration coverage {}: {}", name, status));
        return new Batch(List.copyOf(capture.conversions), Map.copyOf(capture.nodes), coverage, Set.copyOf(handled), Set.copyOf(rejectedOutputs));
    }

    private static void rejectOutput(RecipeHolder<?> recipe, MinecraftServer server, Set<String> rejected) {
        try {
            var output = recipe.value().getResultItem(server.registryAccess());
            if (!output.isEmpty()) rejected.add(NormalizedKeys.item(output, server.registryAccess()));
        } catch (RuntimeException | LinkageError unavailable) { diagnostic(recipe.id().toString(), unavailable); }
    }

    private static boolean ignored(String id) {
        return AutoEMCConfig.COMMON.ignoredRecipePatterns.get().stream().anyMatch(pattern ->
                id.matches(java.util.regex.Pattern.quote(pattern).replace("*", "\\E.*\\Q")));
    }
    private static void diagnostic(String id, Throwable error) { AutoEMC.LOGGER.warn("Skipped integration {}: {}", id, error.toString()); }

    public static final class Capture implements IMappingCollector<NormalizedSimpleStack, Long>, INSSFakeGroupManager {
        private final MinecraftServer server;
        public final List<EmcConversion> conversions = new ArrayList<>();
        public final Map<String, NormalizedSimpleStack> nodes = new LinkedHashMap<>();
        private record GroupKey(Map<NormalizedSimpleStack, Integer> members, boolean ingredient) {}
        private final Map<GroupKey, NormalizedSimpleStack> groups = new HashMap<>();
        private static long sequence;
        public Capture(MinecraftServer server) { this.server = server; }
        private String node(NormalizedSimpleStack stack) {
            String key = NormalizedKeys.key(stack, server.registryAccess());
            if (nodes.putIfAbsent(key, stack) == null && stack instanceof NSSTag tag && tag.representsTag()) {
                tag.forEachElement(element -> {
                    String member = node(element);
                    EmcConversion alias = conversion(1, key, EmcConversion.Phase.RECIPE);
                    alias.inputs.add(new EmcConversion.Input("normalized", member, 1)); conversions.add(alias);
                });
            }
            return key;
        }
        private EmcConversion conversion(int count, String output, EmcConversion.Phase phase) {
            EmcConversion conversion = new EmcConversion(); conversion.normalized = true;
            conversion.mapperId = "integration_831"; conversion.conversionId = "conversion/" + conversions.size();
            conversion.output = output; conversion.outputCount = count; conversion.phase = phase; return conversion;
        }
        private void collect(int count, NormalizedSimpleStack output, Object2IntMap<NormalizedSimpleStack> inputs, EmcConversion.Phase phase) {
            if (count <= 0 || inputs.isEmpty()) throw new IllegalArgumentException("Empty integration conversion");
            EmcConversion conversion = conversion(count, node(output), phase);
            inputs.forEach((stack, amount) -> { if (amount != 0) conversion.inputs.add(new EmcConversion.Input("normalized", node(stack), amount)); });
            conversions.add(conversion);
        }
        public void append(Capture transaction, String source) {
            transaction.conversions.forEach(c -> c.conversionId = source + "/" + c.conversionId);
            nodes.putAll(transaction.nodes); conversions.addAll(transaction.conversions);
        }
        @Override public void addConversion(int count, NormalizedSimpleStack output, Object2IntMap<NormalizedSimpleStack> inputs) { collect(count, output, inputs, EmcConversion.Phase.RECIPE); }
        @Override public void addConversion(int count, NormalizedSimpleStack output, Iterable<NormalizedSimpleStack> inputs) { addConversion(count, output, quantities(inputs)); }
        @Override public void setValueBefore(NormalizedSimpleStack stack, Long value) { seed(stack, value, EmcConversion.Phase.BEFORE); }
        @Override public void setValueAfter(NormalizedSimpleStack stack, Long value) { seed(stack, value, EmcConversion.Phase.AFTER); }
        private void seed(NormalizedSimpleStack stack, long value, EmcConversion.Phase phase) {
            if (value < 0) throw new IllegalArgumentException("Negative integration seed");
            if (stack instanceof NSSTag tag && tag.representsTag()) tag.forEachElement(member -> seed(member, value, phase));
            else { EmcConversion conversion = conversion(1, node(stack), phase); conversion.fixedValue = value; conversions.add(conversion); }
        }
        public void fixed(int count, NormalizedSimpleStack output, Object2IntMap<NormalizedSimpleStack> inputs) { collect(count, output, inputs, EmcConversion.Phase.FIXED_CONVERSION); }
        public void customConversion(moze_intel.projecte.api.conversion.CustomConversion conversion, boolean fixed) {
            java.util.function.Consumer<NormalizedSimpleStack> add = output -> collect(conversion.count(), output,
                    conversion.ingredients(), fixed ? EmcConversion.Phase.FIXED_CONVERSION : EmcConversion.Phase.RECIPE);
            if (conversion.propagateTags()) conversion.output().forSelfAndEachElement(add);
            else add.accept(conversion.output());
        }
        @Override public void setValueFromConversion(int count, NormalizedSimpleStack output, Object2IntMap<NormalizedSimpleStack> inputs) { fixed(count, output, inputs); }
        @Override public void setValueFromConversion(int count, NormalizedSimpleStack output, Iterable<NormalizedSimpleStack> inputs) { fixed(count, output, quantities(inputs)); }
        @Override public void finishCollection(HolderLookup.Provider provider) {}
        private Object2IntMap<NormalizedSimpleStack> quantities(Iterable<NormalizedSimpleStack> inputs) {
            Object2IntMap<NormalizedSimpleStack> result = new Object2IntOpenHashMap<>(); inputs.forEach(n -> result.mergeInt(n, 1, Math::addExact)); return result;
        }
        @Override public FakeGroupData getOrCreateFakeGroup(Object2IntMap<NormalizedSimpleStack> inputs, boolean ingredient, boolean skipConversions) {
            GroupKey key = new GroupKey(Map.copyOf(inputs), ingredient); NormalizedSimpleStack prior = groups.get(key);
            if (prior != null) return new FakeGroupData(prior, false);
            NormalizedSimpleStack dummy = NSSFake.create("autoemc_group_" + sequence++); groups.put(key, dummy);
            if (!skipConversions) {
                if (ingredient) inputs.forEach((stack, amount) -> {
                    Object2IntMap<NormalizedSimpleStack> alternative = new Object2IntOpenHashMap<>();
                    alternative.put(stack, amount); addConversion(1, dummy, alternative);
                });
                else addConversion(1, dummy, inputs);
            }
            return new FakeGroupData(dummy, true);
        }
        @Override public FakeGroupData getOrCreateFakeGroupDirect(Object2IntMap<NormalizedSimpleStack> inputs, boolean ingredient, boolean skipConversions) {
            return getOrCreateFakeGroup(inputs, ingredient, skipConversions);
        }
    }
}
