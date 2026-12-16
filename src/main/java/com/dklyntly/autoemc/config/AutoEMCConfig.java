package com.dklyntly.autoemc.config;

import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class AutoEMCConfig {

    public static final ModConfigSpec COMMON_SPEC;
    public static final Common COMMON;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        COMMON = new Common(builder);
        COMMON_SPEC = builder.build();
    }

    /** Config layout introduced with AutoEMC 3.0. */
    public static final int CURRENT_CONFIG_VERSION = 3;

    /**
     * Upgrades configs written by AutoEMC 2.x. Settings the player never touched (still
     * equal to the old default) move to the new default; edited settings are kept, except
     * that legacy {@code #forge:} tags are rewritten to their {@code #c:} names.
     * Returns a short description of what changed, or null when nothing did.
     */
    public static String migrate() {
        Common c = COMMON;
        if (c.configVersion.get() >= CURRENT_CONFIG_VERSION) return null;
        List<String> changed = new ArrayList<String>();
        replaceIfDefault(c.strongNamespaces, Arrays.asList("allthemodium"), changed, "strongNamespaces");
        replaceIfDefault(c.strongItems, Arrays.asList("allthemodium:allthemodium_helmet", "allthemodium:allthemodium_chestplate",
                "allthemodium:allthemodium_leggings", "allthemodium:allthemodium_boots"), changed, "strongItems");
        replaceIfDefault(c.strongKeywords, Arrays.asList("allthemodium", "wyvern"), changed, "strongKeywords");
        replaceIfDefault(c.veryStrongKeywords, Arrays.asList("vibranium", "draconic", "draconium", "awakened"), changed, "veryStrongKeywords");
        replaceIfDefault(c.opKeywords, Arrays.asList("chaos", "chaotic", "chaot", "infin", "inifin", "infiniet", "creative", "creativ", "unobtainium"),
                changed, "opKeywords");
        if (Arrays.asList("projecte:evertide_amulet", "projecte:volcanite_amulet").equals(new ArrayList<Object>(c.reusableCatalystPatterns.get()))) {
            c.reusableCatalystPatterns.set(new ArrayList<String>(Arrays.asList(
                    "projecte:evertide_amulet", "projecte:volcanite_amulet", "blueprint", "_mold", "_mould")));
            changed.add("reusableCatalystPatterns");
        }
        rewriteForgeTags(c.projectEIntegrationBaselines, changed, "projectEIntegrationBaselines");
        rewriteForgeTags(c.fixedEmcOverrides, changed, "fixedEmcOverrides");
        rewriteForgeTags(c.noEmcPatterns, changed, "noEmcPatterns");
        c.configVersion.set(CURRENT_CONFIG_VERSION);
        try {
            COMMON_SPEC.save();
        } catch (Throwable ignored) {
            // Values are still applied in memory; they are saved the next time the file is written.
        }
        return changed.isEmpty() ? "" : String.join(", ", changed);
    }

    private static void replaceIfDefault(ModConfigSpec.ConfigValue<List<? extends String>> value, List<String> oldDefault,
                                         List<String> changed, String name) {
        if (oldDefault.equals(new ArrayList<Object>(value.get()))) {
            value.set(new ArrayList<String>());
            changed.add(name);
        }
    }

    private static void rewriteForgeTags(ModConfigSpec.ConfigValue<List<? extends String>> value, List<String> changed, String name) {
        List<String> out = new ArrayList<String>();
        boolean any = false;
        for (String entry : value.get()) {
            String trimmed = entry.trim();
            if (trimmed.startsWith("#forge:")) {
                int eq = trimmed.indexOf('=');
                String tag = eq < 0 ? trimmed : trimmed.substring(0, eq);
                String rest = eq < 0 ? "" : trimmed.substring(eq);
                out.add("#" + com.dklyntly.autoemc.core.TagAliases.canonical(tag) + rest);
                any = true;
            } else {
                out.add(entry);
            }
        }
        if (any) {
            value.set(out);
            changed.add(name + " (#forge: -> #c:)");
        }
    }

    public static class Common {

        public final ModConfigSpec.IntValue configVersion;
        public final ModConfigSpec.BooleanValue enabled;
        public final ModConfigSpec.ConfigValue<List<? extends String>> protectedNamespaces;
        public final ModConfigSpec.ConfigValue<List<? extends String>> itemBlacklist;
        public final ModConfigSpec.ConfigValue<List<? extends String>> itemWhitelist;
        public final ModConfigSpec.ConfigValue<List<? extends String>> recipeBlacklist;
        public final ModConfigSpec.LongValue maxGeneratedEmc;
        public final ModConfigSpec.BooleanValue treatDamageableIngredientsAsTools;
        public final ModConfigSpec.BooleanValue readGenericMachineRecipes;
        public final ModConfigSpec.BooleanValue useAutoEmcMachineMappers;
        public final ModConfigSpec.BooleanValue skipItemGeneratingRecipeTypes;
        public final ModConfigSpec.BooleanValue logAddedItems;
        public final ModConfigSpec.BooleanValue alwaysRescan;
        public final ModConfigSpec.BooleanValue reloadProjectEAfterWrite;

        public final ModConfigSpec.BooleanValue chatNotifications;
        public final ModConfigSpec.IntValue itemsPerTick;
        public final ModConfigSpec.IntValue progressUpdatePercent;
        public final ModConfigSpec.IntValue chatVerbosity;
        public final ModConfigSpec.BooleanValue adaptiveBatchSizing;
        public final ModConfigSpec.DoubleValue adaptiveBatchTargetMs;
        public final ModConfigSpec.LongValue highEmcWarningThreshold;

        public final ModConfigSpec.BooleanValue solveRecipes;
        public final ModConfigSpec.BooleanValue useMapperFramework;
        public final ModConfigSpec.BooleanValue useBundledProjectEMappingConversions;
        public final ModConfigSpec.IntValue minimumUsableRecipesBeforeFallback;
        public final ModConfigSpec.ConfigValue<List<? extends String>> fixedEmcOverrides;
        public final ModConfigSpec.ConfigValue<List<? extends String>> noEmcPatterns;
        public final ModConfigSpec.ConfigValue<List<? extends String>> ignoredRecipePatterns;
        public final ModConfigSpec.ConfigValue<List<? extends String>> reusableCatalystPatterns;

        public final ModConfigSpec.BooleanValue useFallbackForUnsolvable;
        public final ModConfigSpec.LongValue commonBase;
        public final ModConfigSpec.LongValue uncommonBase;
        public final ModConfigSpec.LongValue rareBase;
        public final ModConfigSpec.LongValue epicBase;
        public final ModConfigSpec.DoubleValue unstackableMultiplier;
        public final ModConfigSpec.DoubleValue lowStackMultiplier;
        public final ModConfigSpec.IntValue lowStackThreshold;
        public final ModConfigSpec.DoubleValue durabilityPerPoint;
        public final ModConfigSpec.LongValue minimumEmc;
        public final ModConfigSpec.BooleanValue useForgeTagFallback;
        public final ModConfigSpec.BooleanValue useProjectEIntegrationBaselines;
        public final ModConfigSpec.ConfigValue<List<? extends String>> projectEIntegrationBaselines;
        public final ModConfigSpec.ConfigValue<List<? extends String>> tagFallbackMaterials;
        public final ModConfigSpec.ConfigValue<List<? extends String>> tagFallbackForms;
        public final ModConfigSpec.ConfigValue<List<? extends String>> tagFallbackNamespaces;
        public final ModConfigSpec.ConfigValue<List<? extends String>> oreVariantMultipliers;
        public final ModConfigSpec.BooleanValue giveCreativeNoRecipeItemsOneEmc;
        public final ModConfigSpec.ConfigValue<List<? extends String>> protectedCheapFallbackPatterns;

        public final ModConfigSpec.ConfigValue<List<? extends String>> strongNamespaces;
        public final ModConfigSpec.ConfigValue<List<? extends String>> strongItems;
        public final ModConfigSpec.ConfigValue<List<? extends String>> strongKeywords;
        public final ModConfigSpec.LongValue strongMinimumEmc;
        public final ModConfigSpec.ConfigValue<List<? extends String>> veryStrongNamespaces;
        public final ModConfigSpec.ConfigValue<List<? extends String>> veryStrongItems;
        public final ModConfigSpec.ConfigValue<List<? extends String>> veryStrongKeywords;
        public final ModConfigSpec.LongValue veryStrongMinimumEmc;
        public final ModConfigSpec.ConfigValue<List<? extends String>> opNamespaces;
        public final ModConfigSpec.ConfigValue<List<? extends String>> opItems;
        public final ModConfigSpec.ConfigValue<List<? extends String>> opKeywords;
        public final ModConfigSpec.LongValue opMinimumEmc;

        public final ModConfigSpec.BooleanValue scanNbtVariants;
        public final ModConfigSpec.BooleanValue runNbtPassAfterBasicPass;
        public final ModConfigSpec.IntValue maxNbtVariantsPerItem;
        public final ModConfigSpec.BooleanValue useNbtMaterialResolvers;
        public final ModConfigSpec.BooleanValue useLiveNbtMaterialResolution;
        public final ModConfigSpec.LongValue liveNbtResolverSeedValue;
        public final ModConfigSpec.ConfigValue<List<? extends String>> nbtMaterialMultipliers;

        Common(ModConfigSpec.Builder builder) {
            builder.comment("AutoEMC - recipe-first EMC generator for items ProjectE leaves unmapped")
                    .push("general");

            configVersion = builder
                    .comment("Internal. Used to upgrade old AutoEMC configs to the 3.x defaults. Do not edit.")
                    .defineInRange("configVersion", 0, 0, Integer.MAX_VALUE);

            enabled = builder
                    .comment("Master switch. If false, AutoEMC does nothing.")
                    .define("enabled", true);

            logAddedItems = builder
                    .comment("Log every generated EMC entry. Leave false for large modpacks.")
                    .define("logAddedItems", false);

            alwaysRescan = builder
                    .comment("Run a fresh AutoEMC scan every server start, ignoring the saved scan signature.")
                    .define("alwaysRescan", false);

            reloadProjectEAfterWrite = builder
                    .comment("Automatically run /reload after writing custom_emc.json.",
                            "Default false; restart instead unless your pack reliably reloads all recipes.")
                    .define("reloadProjectEAfterWrite", false);

            builder.pop();

            builder.comment("Which items AutoEMC may give EMC to. Every list accepts:",
                            "  modid:item_id     an exact item",
                            "  modid:*_ingot     a glob (* matches anything)",
                            "  @modid            every item of a mod",
                            "  #c:ingots/tin     every item in an item tag (#forge: tags are read as #c: too)")
                    .push("filters");

            protectedNamespaces = builder
                    .comment("Mods whose items AutoEMC never prices. ProjectE already values vanilla and its own items,",
                            "so pricing them again only causes wrong values (diamond = 8, cobblestone = 16385).")
                    .defineList("protectedNamespaces", new ArrayList<String>(Arrays.asList("minecraft", "projecte")), o -> o instanceof String);

            itemBlacklist = builder
                    .comment("Items AutoEMC must leave without EMC. Recipes that need them are skipped.")
                    .defineList("itemBlacklist", new ArrayList<String>(), o -> o instanceof String);

            itemWhitelist = builder
                    .comment("If not empty, AutoEMC only writes EMC for items matching this list (other items are still used as ingredients).")
                    .defineList("itemWhitelist", new ArrayList<String>(), o -> o instanceof String);

            recipeBlacklist = builder
                    .comment("Recipes AutoEMC ignores. Accepts recipe ids, globs, @modid, and type:<recipe_type> (e.g. type:mekanism:combining).")
                    .defineList("recipeBlacklist", new ArrayList<String>(), o -> o instanceof String);

            builder.pop();

            builder.comment("Progress messages. Every status message is always written to latest.log.",
                            "With chatNotifications enabled, the same status is also sent to all online players.")
                    .push("progress");

            chatNotifications = builder
                    .comment("Show AutoEMC start, skip, progress, warning, and completion messages in Minecraft chat.")
                    .define("chatNotifications", true);

            itemsPerTick = builder
                    .comment("How many registry items or recipes AutoEMC processes per server tick.",
                            "Lower values make startup smoother; higher values finish sooner.")
                    .defineInRange("itemsPerTick", 500, 1, 5000);

            progressUpdatePercent = builder
                    .comment("Send a progress update every N percent. Use 25 for 25%, 50%, 75%, 100%.",
                            "Only applies in chat when chatVerbosity is set to 2 (verbose).")
                    .defineInRange("progressUpdatePercent", 5, 1, 100);

            chatVerbosity = builder
                    .comment("How much detail AutoEMC sends to in-game chat. The full detail is always",
                            "written to latest.log and config/autoemc/autoemc-debug.log regardless of this setting.",
                            "0 = minimal: only start, finish, and warnings/errors.",
                            "1 = normal (default): the above, plus one short update per stage (recommended).",
                            "2 = verbose: everything, including percent progress and every recipe-solving pass.")
                    .defineInRange("chatVerbosity", 1, 0, 2);

            adaptiveBatchSizing = builder
                    .comment("Automatically reduce AutoEMC work per tick when the server is busy, then recover when ticks are healthy.")
                    .define("adaptiveBatchSizing", true);

            adaptiveBatchTargetMs = builder
                    .comment("Target AutoEMC work time per server tick when adaptiveBatchSizing is enabled.")
                    .defineInRange("adaptiveBatchTargetMs", 15.0, 0.25, 100.0);

            highEmcWarningThreshold = builder
                    .comment("Write a debug-log warning when AutoEMC generates an EMC value at or above this amount.",
                            "This is only a warning, not a cap. Use 0 to disable.")
                    .defineInRange("highEmcWarningThreshold", 1_000_000_000_000L, 0L, Long.MAX_VALUE);

            builder.pop();

            builder.comment("Recipe solving. AutoEMC tries recipes before fallback.",
                            "Only recipes whose ingredients already have EMC can produce a recipe-derived EMC value.")
                    .push("recipeSolving");

            solveRecipes = builder
                    .comment("Calculate missing EMC values from loaded recipes before using fallback.")
                    .define("solveRecipes", true);

            useMapperFramework = builder
                    .comment("Run AutoEMC's ProjectE-style mapper framework before recipe solving.",
                            "This is where bundled and mod-specific mapper behavior plugs into the solver graph.")
                    .define("useMapperFramework", true);

            useBundledProjectEMappingConversions = builder
                    .comment("Use bundled ProjectE/ProjectE Integration style conversion mappings as extra recipe edges.",
                            "These are backported from a ProjectE 1.20.1 mapping dump plus ProjectE Integration custom conversions,",
                            "and are applied only when matching items/tags exist.")
                    .define("useBundledProjectEMappingConversions", true);



            maxGeneratedEmc = builder
                    .comment("Hard cap for any value AutoEMC writes. Items that would cost more are left unpriced and listed in the log.")
                    .defineInRange("maxGeneratedEmc", 1_000_000_000_000L, 1L, Long.MAX_VALUE);

            treatDamageableIngredientsAsTools = builder
                    .comment("In crafting recipes, an unstackable damageable ingredient (hammer, knife, saw...) is treated as a tool",
                            "that is not used up, unless the recipe output is itself a damageable item.")
                    .define("treatDamageableIngredientsAsTools", true);

            readGenericMachineRecipes = builder
                    .comment("Read machine recipes from mods that AutoEMC has no special support for, using their recipe JSON",
                            "(ingredients + result). Molds, blueprints and other reusable parts are not counted.")
                    .define("readGenericMachineRecipes", true);

            useAutoEmcMachineMappers = builder
                    .comment("Run AutoEMC's own machine mappers (Oritech, AdvancedAE, ExtendedAE, Powah, Create and Modern",
                            "Industrialization addons, Aether, Integrated Dynamics and more). They read each recipe with its own",
                            "serializer, including fluids, and leave recipes a bundled ProjectE Integration mapper already handles.")
                    .define("useAutoEmcMachineMappers", true);

            skipItemGeneratingRecipeTypes = builder
                    .comment("Never price items through recipe types that make items from nothing or undo crafting",
                            "(Botany Pots, Hostile Neural Networks, Reliquary alkahestry, uncrafting, salvaging, laser drills).")
                    .define("skipItemGeneratingRecipeTypes", true);

            minimumUsableRecipesBeforeFallback = builder
                    .comment("Safety guard: if fewer recipes than this load, normal fallback does not run.",
                            "Set to 0 to disable this guard.")
                    .defineInRange("minimumUsableRecipesBeforeFallback", 50, 0, 1_000_000);






            fixedEmcOverrides = builder
                    .comment("Pack-author fixed values. Format: item_id=value. These override recipe and fallback calculations.")
                    .defineList("fixedEmcOverrides", new ArrayList<String>(), o -> o instanceof String);

            noEmcPatterns = builder
                    .comment("Item-id fragments that AutoEMC must leave unpriced. Useful for creative or unresolved generators.")
                    .defineList("noEmcPatterns", new ArrayList<String>(), o -> o instanceof String);

            ignoredRecipePatterns = builder
                    .comment("Recipe-id fragments excluded from EMC solving when their runtime behavior cannot be represented safely.")
                    .defineList("ignoredRecipePatterns", new ArrayList<String>(), o -> o instanceof String);

            reusableCatalystPatterns = builder
                    .comment("Item-id fragments treated as reusable recipe catalysts even when a custom recipe does not expose its remainder.",
                            "ProjectE amulets are included because their world/crafting transformations do not consume the amulet.")
                    .defineList("reusableCatalystPatterns", new ArrayList<String>(Arrays.asList(
                            "projecte:evertide_amulet", "projecte:volcanite_amulet", "blueprint", "_mold", "_mould"
                    )), o -> o instanceof String);

            builder.pop();

            builder.comment("Normal fallback. This is used only when ProjectE and recipe solving both fail.")
                    .push("normalFallback");

            useFallbackForUnsolvable = builder
                    .comment("Give items that still cannot be recipe-priced a fallback EMC value. Enabled by default.")
                    .define("useFallbackForUnsolvable", true);



            commonBase = builder.defineInRange("commonBase", 8L, 0L, Long.MAX_VALUE);
            uncommonBase = builder.defineInRange("uncommonBase", 64L, 0L, Long.MAX_VALUE);
            rareBase = builder.defineInRange("rareBase", 512L, 0L, Long.MAX_VALUE);
            epicBase = builder.defineInRange("epicBase", 4096L, 0L, Long.MAX_VALUE);

            unstackableMultiplier = builder
                    .comment("Multiplier for items with max stack size 1.")
                    .defineInRange("unstackableMultiplier", 4.0, 0.0, 1000.0);

            lowStackMultiplier = builder
                    .comment("Multiplier for items that stack below lowStackThreshold but above 1.")
                    .defineInRange("lowStackMultiplier", 2.0, 0.0, 1000.0);

            lowStackThreshold = builder
                    .comment("Maximum stack size that receives lowStackMultiplier.")
                    .defineInRange("lowStackThreshold", 16, 1, 64);

            durabilityPerPoint = builder
                    .comment("Fallback EMC added per point of max durability.")
                    .defineInRange("durabilityPerPoint", 0.75, 0.0, 1000.0);

            minimumEmc = builder
                    .comment("Lowest possible normal fallback value.")
                    .defineInRange("minimumEmc", 1L, 1L, Long.MAX_VALUE);

            useForgeTagFallback = builder
                    .comment("Use Forge item tags before rarity fallback for unknown source materials.",
                            "This keeps tagged modded ores/gems/ingots/dusts from collapsing to the same value as dirt.")
                    .define("useForgeTagFallback", true);

            useProjectEIntegrationBaselines = builder
                    .comment("Use bundled values harvested from ProjectE Integration/ProjectE defaults as recipe-solving anchors.",
                            "These entries seed missing items before recipe solving, and still act as fallback before generic tag values.")
                    .define("useProjectEIntegrationBaselines", true);

            projectEIntegrationBaselines = builder
                    .comment("ProjectE Integration style baseline values. Format: item_or_#tag=value.",
                            "Examples: allthemodium:allthemodium_ingot=122800 or #c:ingots/zinc=128.",
                            "Legacy #forge aliases use #c only when that exact #c tag exists; other paths are retained.")
                    .defineList("projectEIntegrationBaselines", defaultProjectEIntegrationBaselines(), o -> o instanceof String);

            tagFallbackMaterials = builder
                    .comment("Material values used with common tags like c:ores/tin, c:ingots/copper, c:gems/diamond.",
                            "Format: material=value. Add aliases as separate entries, e.g. aluminium=256 and aluminum=256.")
                    .defineList("tagFallbackMaterials", defaultTagFallbackMaterials(), o -> o instanceof String);

            tagFallbackForms = builder
                    .comment("Form multipliers used with Forge material tags.",
                            "Format: tag_folder=multiplier. Examples: storage_blocks=9, nuggets=0.111111, gears=4.")
                    .defineList("tagFallbackForms", defaultTagFallbackForms(), o -> o instanceof String);

            tagFallbackNamespaces = builder
                    .comment("Tag namespaces accepted by material fallback.",
                            "Common c tags are the normal path, but some mods expose useful material tags under their own namespace.")
                    .defineList("tagFallbackNamespaces", defaultTagFallbackNamespaces(), o -> o instanceof String);

            oreVariantMultipliers = builder
                    .comment("Extra multipliers for ore item ids when tag fallback prices an ore.",
                            "This is a rarity/progression heuristic, not exact worldgen math.",
                            "Format: item_id_fragment=multiplier. Examples: nether_=1.5, end_=2.0, deepslate_=1.25.")
                    .defineList("oreVariantMultipliers", defaultOreVariantMultipliers(), o -> o instanceof String);

            giveCreativeNoRecipeItemsOneEmc = builder
                    .comment("Give creative/no-recipe items exactly 1 EMC.",
                            "This applies only to items AutoEMC's creative-no-recipe safety bucket would price at 1 EMC.",
                            "Turn this off to leave those items unpriced instead.")
                    .define("giveCreativeNoRecipeItemsOneEmc", true);

            protectedCheapFallbackPatterns = builder
                    .comment("Item id fragments that must never receive cheap rarity/tag fallback.",
                            "Use this for creative, infinite, or endgame-cycle items. NBT variants for these ids are only written when a material resolver prices them.",
                            "Matching is case-insensitive substring matching against the normalized item id.")
                    .defineList("protectedCheapFallbackPatterns", defaultProtectedCheapFallbackPatterns(), o -> o instanceof String);

            builder.pop();

            builder.comment("Progression tiers (opt-in). Only used as a starting estimate for items that have NO usable recipe.",
                            "Recipe-derived values always win, and tiers no longer spread to items crafted from tiered items.",
                            "Keywords match whole words of the item path (e.g. \"chaos\" matches chaos_shard, not chaosmod:dirt).")
                    .push("progressionTiers");

            strongNamespaces = builder.defineList("strongNamespaces",
                    new ArrayList<String>(), o -> o instanceof String);
            strongItems = builder.defineList("strongItems",
                    new ArrayList<String>(), o -> o instanceof String);
            strongKeywords = builder.defineList("strongKeywords",
                    new ArrayList<String>(), o -> o instanceof String);
            strongMinimumEmc = builder.defineInRange("strongMinimumEmc", 1_000_000L, 1L, Long.MAX_VALUE);

            veryStrongNamespaces = builder.defineList("veryStrongNamespaces",
                    new ArrayList<String>(), o -> o instanceof String);
            veryStrongItems = builder.defineList("veryStrongItems",
                    new ArrayList<String>(), o -> o instanceof String);
            veryStrongKeywords = builder.defineList("veryStrongKeywords",
                    new ArrayList<String>(), o -> o instanceof String);
            veryStrongMinimumEmc = builder.defineInRange("veryStrongMinimumEmc", 1_000_000_000L, 1L, Long.MAX_VALUE);

            opNamespaces = builder.defineList("opNamespaces",
                    new ArrayList<String>(), o -> o instanceof String);
            opItems = builder.defineList("opItems",
                    new ArrayList<String>(), o -> o instanceof String);
            opKeywords = builder.defineList("opKeywords",
                    new ArrayList<String>(), o -> o instanceof String);
            opMinimumEmc = builder.defineInRange("opMinimumEmc", 1_000_000_000_000L, 1L, Long.MAX_VALUE);

            builder.pop();

            builder.comment("Optional NBT fallback pass. Recipe solving uses normal item IDs.",
                            "NBT scanning uses variants exposed by each item's creative tab listing.")
                    .push("nbt");

            scanNbtVariants = builder
                    .comment("Include NBT-distinct fallback entries such as potions, enchanted books, and material-tagged items.")
                    .define("scanNbtVariants", false);

            runNbtPassAfterBasicPass = builder
                    .comment("Legacy alias for scanNbtVariants. Kept for old configs; prefer scanNbtVariants.")
                    .define("runNbtPassAfterBasicPass", false);

            maxNbtVariantsPerItem = builder
                    .comment("Maximum creative-tab NBT variants AutoEMC will write for one item id.",
                            "Prevents buggy or combinatorial item variant lists from bloating custom_emc.json.")
                    .defineInRange("maxNbtVariantsPerItem", 64, 1, 4096);

            useNbtMaterialResolvers = builder
                    .comment("Use mod-specific NBT material resolvers before plain tag/rarity fallback.",
                            "This lets one item id with material NBT, such as Avaritia singularities, get material-specific EMC.")
                    .define("useNbtMaterialResolvers", true);

            useLiveNbtMaterialResolution = builder
                    .comment("Register AutoEMC's NBT material resolvers with ProjectE's live NBT value processor.",
                            "This lets supported tagged stacks resolve on demand when ProjectE asks for their EMC.")
                    .define("useLiveNbtMaterialResolution", true);

            liveNbtResolverSeedValue = builder
                    .comment("Tiny base EMC value seeded for supported NBT material item ids so ProjectE calls the live NBT processor.",
                            "The live processor replaces this value for tagged stacks and does not override higher exact values.")
                    .defineInRange("liveNbtResolverSeedValue", 1L, 1L, Long.MAX_VALUE);

            nbtMaterialMultipliers = builder
                    .comment("NBT material resolver multipliers. Format: resolver_id=multiplier.",
                            "Example: avaritia_singularity=512 prices singularities as 512 of the resolved material.")
                    .defineList("nbtMaterialMultipliers", defaultNbtMaterialMultipliers(), o -> o instanceof String);

            builder.pop();
        }

        private static List<String> defaultTagFallbackMaterials() {
            return new ArrayList<String>(Arrays.asList(
                    "charcoal=32",
                    "coal=128",
                    "sulfur=128",
                    "sulphur=128",
                    "niter=128",
                    "saltpeter=128",
                    "apatite=256",
                    "quartz=256",
                    "certus_quartz=256",
                    "charged_certus_quartz=512",
                    "fluix=512",
                    "fluorite=256",
                    "copper=85",
                    "tin=256",
                    "zinc=256",
                    "aluminum=256",
                    "aluminium=256",
                    "bauxite=256",
                    "lead=512",
                    "silver=512",
                    "nickel=1024",
                    "ferrous=1024",
                    "osmium=1024",
                    "iesnium=4096",
                    "iron=256",
                    "gold=2048",
                    "lapis=864",
                    "redstone=64",
                    "glowstone=384",
                    "diamond=8192",
                    "emerald=8192",
                    "netherite=16384",
                    "steel=512",
                    "bronze=384",
                    "brass=384",
                    "electrum=1280",
                    "invar=768",
                    "constantan=768",
                    "signalum=2048",
                    "lumium=2048",
                    "enderium=4096",
                    "uranium=4096",
                    "yellorium=4096",
                    "cyanite=2048",
                    "platinum=4096",
                    "iridium=8192",
                    "titanium=4096",
                    "tungsten=8192",
                    "tungstensteel=8192",
                    "chrome=4096",
                    "chromium=4096",
                    "cobalt=2048",
                    "ardite=2048",
                    "manyullyn=4096",
                    "mithril=4096",
                    "orichalcum=4096",
                    "adamantite=8192",
                    "cinnabar=512",
                    "ruby=4096",
                    "sapphire=4096",
                    "peridot=4096",
                    "topaz=4096",
                    "amethyst=4096",
                    "carnelian=4096",
                    "malachite=4096",
                    "moonstone=4096",
                    "onyx=4096",
                    "aquamarine=4096",
                    "mana=4096",
                    "bitumen=128",
                    "prosperity=512",
                    "inferium=512",
                    "prudentium=2048",
                    "tertium=8192",
                    "imperium=32768",
                    "supremium=131072",
                    "insanium=524288",
                    "draconium=2048",
                    "awakened_draconium=262144",
                    "allthemodium=122800",
                    "vibranium=245600",
                    "unobtainium=491200"
            ));
        }

        private static List<String> defaultProjectEIntegrationBaselines() {
            return com.dklyntly.autoemc.integration.BundledIntegrationDefaults.baselines();
        }

        private static List<String> defaultTagFallbackForms() {
            return new ArrayList<String>(Arrays.asList(
                    "ores=1.0",
                    "raw_ores=1.0",
                    "raw_materials=1.0",
                    "gems=1.0",
                    "ingots=1.0",
                    "dusts=1.0",
                    "crystals=1.0",
                    "shards=0.25",
                    "clumps=1.0",
                    "clusters=1.0",
                    "chunks=1.0",
                    "pieces=1.0",
                    "nuggets=0.111111",
                    "storage_blocks=9.0",
                    "raw_storage_blocks=9.0",
                    "blocks=9.0",
                    "plates=1.0",
                    "gears=4.0",
                    "rods=0.5",
                    "wires=0.5",
                    "coins=0.111111"
            ));
        }

        private static List<String> defaultTagFallbackNamespaces() {
            return new ArrayList<String>(Arrays.asList(
                    "c",
                    "mekanism",
                    "create"
            ));
        }

        private static List<String> defaultNbtMaterialMultipliers() {
            return new ArrayList<String>(Arrays.asList(
                    "avaritia_singularity=512.0",
                    "roost_chicken=64.0"
            ));
        }

        private static List<String> defaultOreVariantMultipliers() {
            return new ArrayList<String>(Arrays.asList(
                    "deepslate_=1.25",
                    "nether_=1.5",
                    "end_=2.0"
            ));
        }

        private static List<String> defaultProtectedCheapFallbackPatterns() {
            return new ArrayList<String>(Arrays.asList(
                    "creative",
                    "infinity",
                    "allthemodium:_alloy_",
                    "allthemodium:molten_",
                    "allthemodium:vapor_",
                    "draconicadditions:chaos_"
            ));
        }
    }
}

