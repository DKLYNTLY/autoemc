package com.dklyntly.autoemc.smoke;

import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.dklyntly.autoemc.integration.*;
import com.dklyntly.autoemc.storage.*;
import com.google.gson.*;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.event.EMCRemapEvent;
import moze_intel.projecte.api.proxy.IEMCProxy;
import moze_intel.projecte.emc.EMCMappingHandler;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.nio.file.*;
import java.util.*;

/** Only bound to explicit -PsmokeTest development runs; absent from the release JAR. */
@EventBusSubscriber(modid = "autoemc")
public final class ServerSmokeChecks {
    private static MinecraftServer server;
    private static final Map<ItemInfo, Long> anchors = new HashMap<>();
    private static int ticks, phase;
    private static long scanStarted;
    private static boolean remapped;
    private static boolean requested;
    private static long manualValue;
    private static final String EDITED = "minecraft:amethyst_cluster";

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        server = event.getServer();
        AutoEMCConfig.COMMON.fixedEmcOverrides.set(List.of("minecraft:diamond=8", "projecte:red_matter=8"));
        AutoEMCConfig.COMMON.noEmcPatterns.set(List.of("minecraft:diamond", "projecte:red_matter"));
    }
    @SubscribeEvent public static void mapped(EMCRemapEvent event) {
        if (server == null) return;
        remapped = true;
        if (!anchors.isEmpty()) return;
        for (ItemInfo item : EMCMappingHandler.getMappedItems()) {
            long value = IEMCProxy.INSTANCE.getValue(item);
            if (value > 0 && GeneratedEmcIsolation.nativeValue(item)) anchors.put(item, value);
        }
        check(IEMCProxy.INSTANCE.getValue(Items.DIAMOND) == 8192L, "initial diamond value");
        var batch = IntegrationBridge.collect(server);
        boolean companion = ModList.get().isLoaded("projecteintegration");
        check(companion ? batch.conversions().isEmpty() : !batch.conversions().isEmpty(), "companion deferral");
        check(companion || batch.coverage().size() > 90, "full mapper inventory");
        if (ModList.get().isLoaded("the_bumblezone")) {
            var potion = server.getRecipeManager().getRecipes().stream()
                    .filter(recipe -> recipe.value().getClass().getSimpleName().equals("PotionCandleRecipe")).findFirst().orElseThrow();
            String first = com.dklyntly.autoemc.scanner.RecipeFingerprint.of(potion.value(), server.registryAccess());
            check(first.startsWith("network:") && first.equals(com.dklyntly.autoemc.scanner.RecipeFingerprint.of(potion.value(), server.registryAccess())),
                    "Bumblezone JSON-disabled recipe has a complete stable network fingerprint");
        }
        if (!companion && ModList.get().isLoaded("farmersdelight")) {
            for (String family : List.of("FDCookingPotMapper", "FDCuttingBoardMapper", "CWWoodcuttingMapper")) {
                String status = batch.coverage().entrySet().stream().filter(entry -> entry.getKey().endsWith(family))
                        .map(Map.Entry::getValue).findFirst().orElseThrow();
                check(status.matches("mapped=[1-9][0-9]*, skipped/failed=0"), "machine coverage " + family + ": " + status);
            }
        }
        if (!companion && ModList.get().isLoaded("industrialupgrade")) {
            for (String family : List.of("IndustrialUpgradeFluidMapper", "IndustrialUpgradeMapper")) {
                String status = batch.coverage().entrySet().stream().filter(entry -> entry.getKey().endsWith("$" + family))
                        .map(Map.Entry::getValue).findFirst().orElseThrow();
                check(status.matches("mapped=[1-9][0-9]*, skipped/failed=[0-9]+"), "custom recipe inventory " + family + ": " + status);
            }
        }
        // Runtime codecs and adapter arithmetic fixtures, independent of optional machine classes.
        var capture = new IntegrationBridge.Capture(server);
        var nss = moze_intel.projecte.api.nss.NSSItem.createItem(Items.DIAMOND);
        var inputs = new it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap<moze_intel.projecte.api.nss.NormalizedSimpleStack>();
        inputs.put(nss, 2);
        capture.getOrCreateFakeGroup(inputs, true, false);
        check(!capture.conversions.isEmpty() && capture.conversions.getFirst().inputs.getFirst().count == 2, "counted fake groups");
        var emerald = moze_intel.projecte.api.nss.NSSItem.createItem(Items.EMERALD);
        inputs.put(emerald, 3);
        var alternatives = new IntegrationBridge.Capture(server);
        alternatives.getOrCreateFakeGroup(inputs, true, false);
        check(alternatives.conversions.size() == 2 && alternatives.conversions.stream().allMatch(c -> c.inputs.size() == 1), "alternatives are OR conversions");
        var combined = new IntegrationBridge.Capture(server);
        combined.getOrCreateFakeGroup(inputs, false, false);
        check(combined.conversions.size() == 1 && combined.conversions.getFirst().inputs.size() == 2, "multiple output group uses summed counts");
        var fluid = moze_intel.projecte.api.nss.NSSFluid.createFluid(net.minecraft.world.level.material.Fluids.WATER);
        inputs.clear(); inputs.put(fluid, 1000); inputs.put(emerald, -1);
        combined.addConversion(4, nss, inputs);
        var conversion = combined.conversions.getLast();
        check(conversion.outputCount == 4 && conversion.inputs.stream().anyMatch(i -> i.count == 1000 && i.id.startsWith("@fluid/"))
                && conversion.inputs.stream().anyMatch(i -> i.count == -1), "fluid units and returned catalyst credits");
        var named = new net.minecraft.world.item.ItemStack(Items.DIAMOND);
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("fixture"));
        String componentKey = NormalizedKeys.item(named, server.registryAccess());
        check(!componentKey.equals("minecraft:diamond") && componentKey.contains("minecraft:custom_name"), "component-sensitive item identity");
        String plankTag = "{\"tag\":\"minecraft:planks\"}";
        var protectedTags = ProtectedCustomValues.expand(Map.of(plankTag, 0L), Map.of(), server.registryAccess());
        check(!protectedTags.isEmpty() && protectedTags.get("minecraft:oak_planks") == 0L, "manual zero tag protects members");
        lookupFixtures();
        customizedBaselineFixture();
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        if (server == null) return;
        try {
            ticks++;
            if (ticks > 12000) throw new AssertionError("Smoke test timed out at phase " + phase);
            Path state = FMLPaths.CONFIGDIR.get().resolve("autoemc/recipe_solve_state.json");
            if (phase == 0 && ticks >= 10) { scanStarted = System.currentTimeMillis(); reload(); phase = 1; }
            else if (phase == 1 && remapped && !requested) {
                requested = true; server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "autoemc rescan");
            }
            else if (phase == 1 && complete(state)) {
                // 3.0: items in protectedNamespaces (vanilla and ProjectE by default) are never priced.
                // With no other mod present, zero generated values and zero ownership records is the correct result;
                // whenever a non-protected mod adds items, at least one value must be persisted.
                Set<String> protectedNs = new HashSet<>();
                for (String ns : AutoEMCConfig.COMMON.protectedNamespaces.get()) protectedNs.add(ns.trim().toLowerCase(Locale.ROOT));
                boolean priceableModPresent = net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet().stream()
                        .anyMatch(id -> !protectedNs.contains(id.getNamespace()));
                Map<String, Long> generated = CustomEmcFileWriter.readGeneratedValues();
                check(generated.keySet().stream().noneMatch(key -> protectedNs.contains(namespaceOf(key))), "no protected-namespace item claimed: " + generated.keySet());
                check(CustomEmcFileWriter.readCustomValues().keySet().stream().noneMatch(key -> protectedNs.contains(namespaceOf(key))),
                        "no protected-namespace item written to custom_emc.json");
                if (priceableModPresent) check(generated.size() > 0, "generated ownership persisted");
                else check(generated.isEmpty() && JsonParser.parseString(Files.readString(state)).getAsJsonObject().get("writtenEntries").getAsLong() == 0L,
                        "nothing priceable: zero generated values and ownership records");
                check(!generated.containsKey("minecraft:diamond"), "diamond not claimed");
                scanStarted = System.currentTimeMillis(); remapped = false; reload(); phase = 2;
            } else if (phase == 2 && remapped && ticks % 10 == 0) {
                for (var anchor : anchors.entrySet()) check(IEMCProxy.INSTANCE.getValue(anchor.getKey()) == anchor.getValue(), "external value preserved: " + anchor.getKey()
                        + " expected=" + anchor.getValue() + " actual=" + IEMCProxy.INSTANCE.getValue(anchor.getKey()));
                manualValue = CustomEmcFileWriter.readCustomValues().getOrDefault(EDITED, 0L) == 12345L ? 12346L : 12345L;
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "projecte setemc " + manualValue + " " + EDITED);
                scanStarted = System.currentTimeMillis(); remapped = false; reload(); phase = 3;
            } else if (phase == 3 && complete(state)) {
                check(CustomEmcFileWriter.readCustomValues().get(EDITED) == manualValue, "manual edit preserved");
                check(!CustomEmcFileWriter.readGeneratedValues().containsKey(EDITED), "manual edit ownership released");
                Path customFile = FMLPaths.CONFIGDIR.get().resolve("ProjectE/custom_emc.json");
                byte[] beforeCustom = Files.readAllBytes(customFile), beforeState = Files.readAllBytes(state);
                try {
                    Files.writeString(customFile, "{malformed fixture");
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "autoemc rescan");
                    check(Files.readString(customFile).equals("{malformed fixture") && Arrays.equals(beforeState, Files.readAllBytes(state)), "malformed file abort preserves files and state");
                } finally { Files.write(customFile, beforeCustom); }
                GeneratedEmcIsolation.clear();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "autoemc rescan");
                check(Arrays.equals(beforeCustom, Files.readAllBytes(customFile)) && Arrays.equals(beforeState, Files.readAllBytes(state)), "unavailable mapping abort preserves files and state");
                JsonObject report = new JsonObject(); report.addProperty("passed", true);
                report.addProperty("companion", ModList.get().isLoaded("projecteintegration")); report.addProperty("preservedExternalValues", anchors.size());
                Files.writeString(FMLPaths.GAMEDIR.get().resolve("smoke-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
                System.out.println("AUTOEMC_SMOKE_PASSED external=" + anchors.size()); server.halt(false); phase = 4;
            }
        } catch (Throwable error) {
            error.printStackTrace();
            try { Files.writeString(FMLPaths.GAMEDIR.get().resolve("smoke-result.json"), "{\"passed\":false,\"phase\":" + phase + "}"); } catch (Exception ignored) {}
            server.halt(false); phase = 4;
        }
    }
    private static boolean complete(Path state) throws Exception {
        return Files.exists(state) && Files.getLastModifiedTime(state).toMillis() >= scanStarted
                && JsonParser.parseString(Files.readString(state)).getAsJsonObject().get("completed").getAsBoolean();
    }
    private static void reload() { server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload"); }
    private static void lookupFixtures() {
        try {
            Class<?> compatibility = Class.forName("com.dklyntly.autoemc.scanner.EMCAutoFiller$ProjectECompat");
            var lookup = compatibility.getDeclaredMethod("getValue", Object.class, net.minecraft.world.item.ItemStack.class);
            lookup.setAccessible(true);
            check((Long) lookup.invoke(null, new MissingLookup(), new net.minecraft.world.item.ItemStack(Items.DIAMOND)) == 0L, "valid missing lookup");
            try {
                lookup.invoke(null, new FailedLookup(), new net.minecraft.world.item.ItemStack(Items.DIAMOND));
                throw new AssertionError("failed lookup treated as missing");
            } catch (java.lang.reflect.InvocationTargetException expected) {
                check(expected.getCause() instanceof IllegalStateException, "failed lookup raises abort");
            }
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    public static final class MissingLookup { public long getValue(ItemInfo item) { return 0; } }
    public static final class FailedLookup { public long getValue(ItemInfo item) { throw new IllegalStateException("mapping unavailable fixture"); } }
    private static void customizedBaselineFixture() {
        var prior = AutoEMCConfig.COMMON.projectEIntegrationBaselines.get();
        try {
            var configured = new ArrayList<String>(prior);
            configured.add("minecraft:diamond=777");
            AutoEMCConfig.COMMON.projectEIntegrationBaselines.set(configured);
            Class<?> rules = Class.forName("com.dklyntly.autoemc.scanner.EMCAutoFiller$BaselineRules");
            var constructor = rules.getDeclaredConstructor(); constructor.setAccessible(true);
            var customize = rules.getDeclaredMethod("customizedValueFor", net.minecraft.world.item.ItemStack.class); customize.setAccessible(true);
            var ordinary = rules.getDeclaredMethod("valueFor", net.minecraft.world.item.ItemStack.class); ordinary.setAccessible(true);
            Object instance = constructor.newInstance();
            var stack = new net.minecraft.world.item.ItemStack(Items.DIAMOND);
            check((Long) customize.invoke(instance, stack) == 777L && (Long) ordinary.invoke(instance, stack) == 777L, "customized baseline survives companion deferral");
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
        finally { AutoEMCConfig.COMMON.projectEIntegrationBaselines.set(prior); }
    }
    /** Namespace of a plain item id; tag, fluid and component-keyed entries have none. */
    private static String namespaceOf(String key) {
        if (key.startsWith("{") || key.startsWith("#") || key.startsWith("@")) return "";
        int colon = key.indexOf(':');
        return colon < 0 ? "" : key.substring(0, colon).toLowerCase(Locale.ROOT);
    }
    private static void check(boolean condition, String label) { if (!condition) throw new AssertionError(label); }
}
