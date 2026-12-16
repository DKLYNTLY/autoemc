package com.dklyntly.autoemc.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Which recipe types AutoEMC's own machine mappers read, and how. Layouts come from the recipe JSON shipped in
 * ATM10's mod jars (surveyed 2026-12-16, ATM10 8.2, 493 jars). A type matches the first spec whose glob matches;
 * {@link #ITEM_GENERATING} wins over every spec.
 */
public final class MachineRecipeSpecs {
    public static final class Spec {
        private final String id;
        private final List<Pattern> types = new ArrayList<Pattern>();
        private final List<Pattern> excluded = new ArrayList<Pattern>();
        private final MachineRecipeReader.Layout layout;
        private final Set<String> requiredMods;
        private final boolean overlapsProjectEIntegration;

        Spec(String id, String types, String excluded, MachineRecipeReader.Layout layout, boolean overlaps) {
            this.id = id;
            for (String glob : types.split("\\s*,\\s*")) this.types.add(FilterRules.glob(glob.toLowerCase(Locale.ROOT)));
            if (excluded != null && !excluded.isEmpty()) {
                for (String glob : excluded.split("\\s*,\\s*")) this.excluded.add(FilterRules.glob(glob.toLowerCase(Locale.ROOT)));
            }
            this.layout = layout;
            this.requiredMods = Collections.emptySet();
            this.overlapsProjectEIntegration = overlaps;
        }

        public String id() { return id; }
        public MachineRecipeReader.Layout layout() { return layout; }
        public Set<String> requiredMods() { return requiredMods; }
        /** True when a bundled ProjectE Integration addon normally handles these types; this spec only fills gaps. */
        public boolean overlapsProjectEIntegration() { return overlapsProjectEIntegration; }

        boolean matches(String type) {
            for (Pattern pattern : excluded) if (pattern.matcher(type).matches()) return false;
            for (Pattern pattern : types) if (pattern.matcher(type).matches()) return true;
            return false;
        }
    }

    private static MachineRecipeReader.Layout layout(String inputs, String outputs) {
        return MachineRecipeReader.Layout.of(inputs, outputs);
    }

    /**
     * Machines that make items from nothing (generators, farms, drills, mob drops) or undo crafting. Pricing an
     * item through them would make it nearly free, so AutoEMC never reads them, not even with the generic reader.
     */
    public static final List<Pattern> ITEM_GENERATING = globs(
            "botanypots:*", "hostilenetworks:*", "reliquary:alkahestry_*", "reliquary:fragment_to_spawn_egg",
            "twilightforest:uncrafting", "apotheosis:salvaging", "silentgear:salvaging*",
            "industrialforegoing:laser_drill_*", "industrialforegoing:fluid_extractor",
            "xycraft_machines:extractor", "xycraft_machines:ore_tap", "xycraft_machines:isolator",
            "xycraft_machines:atmospheric_vacuum", "xycraft_machines:solidifier",
            "oritech:deep_drill", "productivebees:advanced_beehive", "productivebees:bee_*",
            "productivebees:block_conversion", "productivebees:item_conversion", "productivetrees:tree_pollination",
            "mob_grinding_utils:beheading", "ars_elemental:head_cut", "mekmm:recycler", "mekmm:planting",
            "extendedae:crystal_fixer", "neovitae:meteor", "aether:incubation", "aether:placement_conversion",
            "aether:swet_ball_conversion", "enderio:fire_crafting", "actuallyadditions:mining_lens",
            "justenoughbreeding:*", "cobblegengalore:*", "treetap:*", "environmentaltech:*void*",
            "quarryplus:*");

    private static final List<Spec> SPECS = new ArrayList<Spec>();

    static {
        // Phase 0: gaps in mods ProjectE Integration covers, and their addons that reuse the same recipe shapes.
        SPECS.add(new Spec("create", "create:*",
                "create:emptying, create:sequenced_assembly, create:conversion",
                layout("ingredients", "results"), true));
        SPECS.add(new Spec("create_addons", "createaddition:*, create_dragons_plus:*, create_enchantment_industry:*",
                "createaddition:liquid_burning", layout("ingredients", "results"), false));
        SPECS.add(new Spec("modern_industrialization", "modern_industrialization:*", null,
                layout("item_inputs, fluid_inputs", "item_outputs, fluid_outputs"), true));
        SPECS.add(new Spec("mi_addons", "extended_industrialization:*, industrialization_overdrive:*",
                "extended_industrialization:canning_machine, extended_industrialization:crafting_*",
                layout("item_inputs, fluid_inputs", "item_outputs, fluid_outputs"), false));

        // Phase 1: ATM10 core tech.
        SPECS.add(new Spec("oritech", "oritech:assembler, oritech:atomic_forge, oritech:centrifuge, oritech:centrifuge_fluid, "
                + "oritech:cooler, oritech:foundry, oritech:grinder, oritech:laser, oritech:particle_collision, "
                + "oritech:pulverizer, oritech:refinery", null,
                layout("ingredients, fluidInput", "results, fluidOutputs"), false));
        SPECS.add(new Spec("advanced_ae", "advanced_ae:reaction", null,
                layout("input_items, input_fluid", "output"), false));
        SPECS.add(new Spec("extendedae", "extendedae:circuit_cutter, extendedae:crystal_assembler", null,
                layout("input, input_items, input_fluid", "output"), false));
        SPECS.add(new Spec("powah", "powah:energizing", null, layout("ingredients", "result"), false));
        SPECS.add(new Spec("justdirethings", "justdirethings:goospread, justdirethings:goospread_tag, justdirethings:fluiddrop",
                null, layout("input", "output"), false));
        SPECS.add(new Spec("justdirethings_paxel", "justdirethings:paxel", null,
                layout("base, addition, template", "result"), false));
        SPECS.add(new Spec("aether", "aether:enchanting, aether:freezing", null, layout("ingredient", "result"), false));
        SPECS.add(new Spec("integrateddynamics", "integrateddynamics:squeezer, integrateddynamics:mechanical_squeezer, "
                + "integrateddynamics:drying_basin, integrateddynamics:mechanical_drying_basin", null,
                layout("input_item, input_fluid, fluid", "output_item, output_items, output_fluid"), false));
        SPECS.add(new Spec("mekanism_more_machine", "mekmm:*", null,
                layout("input, item_input, primary_input, secondary_input, tertiary_input, chemical_input, fluid_input",
                        "main_output, output, item_output").catalysts("mold"), false));
        SPECS.add(new Spec("productivebees", "productivebees:centrifuge, productivebees:bottler", null,
                layout("ingredient, fluid", "outputs, result"), false));
        SPECS.add(new Spec("productivetrees", "productivetrees:sawmill", null, layout("input", "output"), false));

        // Phase 2: magic and smaller gaps.
        SPECS.add(new Spec("forbidden_arcanus", "forbidden_arcanus:clibano_combustion", null,
                layout("ingredients", "result"), false));
        SPECS.add(new Spec("theurgy", "theurgy:calcination, theurgy:digestion, theurgy:distillation, theurgy:fermentation, "
                + "theurgy:incubation, theurgy:liquefaction, theurgy:reformation, theurgy:accumulation", null,
                layout("ingredient, ingredients, fluid, solvent, solute, mercury, salt, sulfur, sources", "result")
                        .catalysts("target"), false));
        SPECS.add(new Spec("irons_spellbooks", "irons_spellbooks:alchemist_cauldron_brew, irons_spellbooks:alchemist_cauldron_empty",
                null, layout("base_fluid, fluid, input", "results, result"), false));
        SPECS.add(new Spec("apothic_enchanting", "apothic_enchanting:infusion, apothic_enchanting:keep_nbt_infusion", null,
                layout("input", "result"), false));
        SPECS.add(new Spec("neovitae", "neovitae:alchemytable, neovitae:ara_vitae_recipe, neovitae:array, neovitae:athanor, "
                + "neovitae:athanor_potion, neovitae:hellfire_forge, neovitae:hellfire_forge_transform, neovitae:flask_item_transform",
                null, layout("input, inputs, baseinput, addedinput, transformInput", "output, guaranteed_outputs")
                        .catalysts("tool, catalysts"), false));
        SPECS.add(new Spec("rootsclassic", "rootsclassic:component", null, layout("ingredients", "result"), false));

        // Phase 3: long tail.
        SPECS.add(new Spec("railcraft", "railcraft:blasting, railcraft:coking, railcraft:crusher, railcraft:rolling", null,
                layout("ingredient", "result, outputs"), false));
        SPECS.add(new Spec("ad_astra", "ad_astra:alloying, ad_astra:compressing, ad_astra:cryo_freezing, ad_astra:nasa_workbench, "
                + "ad_astra:refining, ad_astra:oxygen_loading", null, layout("ingredient, ingredients, input", "result"), false));
        SPECS.add(new Spec("extreme_reactors", "bigreactors:reprocessor, bigreactors:fluidizer*", null,
                layout("ingredient, ingredient1, ingredient2, waste, fluid", "result"), false));
        SPECS.add(new Spec("productivemetalworks", "productivemetalworks:item_melting, productivemetalworks:fluid_alloying, "
                + "productivemetalworks:item_casting, productivemetalworks:block_casting", null,
                layout("ingredient, fluid, fluids", "result").catalysts("cast").consumedWhen("cast", "consume_cast"), false));
        SPECS.add(new Spec("xycraft", "xycraft_machines:ark_melter, xycraft_machines:blender, xycraft_machines:centrifuge, "
                + "xycraft_machines:crusher, xycraft_machines:cry_chamber, xycraft_machines:refinery, xycraft_machines:squasher",
                null, layout("ingredient, ingredient_a, ingredient_b, input", "output, output_a, results, result"), false));
        SPECS.add(new Spec("framedblocks", "framedblocks:rotate_shape", null, layout("block", "result").catalysts("tool"), false));
        SPECS.add(new Spec("cataclysm", "cataclysm:weapon_fusion, cataclysm:amethyst_bless", null,
                layout("base, addition, ingredient", "result"), false));
        SPECS.add(new Spec("morered", "morered:soldering", null, layout("ingredients", "result"), false));
        SPECS.add(new Spec("silentgear", "silentgear:alloy_making/metal, silentgear:tool_action", null,
                layout("ingredients, ingredient", "result").catalysts("tool"), false));
    }

    private MachineRecipeSpecs() {}

    public static Spec find(String type) {
        if (type == null) return null;
        String lower = type.toLowerCase(Locale.ROOT);
        for (Spec spec : SPECS) if (spec.matches(lower)) return spec;
        return null;
    }

    public static boolean isItemGenerating(String type) {
        if (type == null) return false;
        String lower = type.toLowerCase(Locale.ROOT);
        for (Pattern pattern : ITEM_GENERATING) if (pattern.matcher(lower).matches()) return true;
        return false;
    }

    public static List<Spec> all() {
        return Collections.unmodifiableList(SPECS);
    }

    private static List<Pattern> globs(String... globs) {
        List<Pattern> result = new ArrayList<Pattern>();
        for (String glob : globs) result.add(FilterRules.glob(glob));
        return result;
    }
}
