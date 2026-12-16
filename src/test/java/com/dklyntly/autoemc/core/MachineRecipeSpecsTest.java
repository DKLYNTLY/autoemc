package com.dklyntly.autoemc.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Every sample is a real recipe from a mod jar in ATM10 8.2 (surveyed 2026-12-16). */
class MachineRecipeSpecsTest {
    private static MachineRecipeReader.Parsed read(String text) {
        JsonObject json = JsonParser.parseString(text).getAsJsonObject();
        MachineRecipeSpecs.Spec spec = MachineRecipeSpecs.find(json.get("type").getAsString());
        assertNotNull(spec, "no spec for " + json.get("type"));
        return MachineRecipeReader.read(json, spec.layout());
    }

    private static MachineRecipeReader.Stack only(MachineRecipeReader.Slot slot) {
        assertEquals(1, slot.alternatives.size(), slot.toString());
        return slot.alternatives.get(0);
    }

    @Test
    void oritechCentrifugeWithFluidTagNoAmountIsOneBucket() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"oritech:centrifuge_fluid\",\"fluidInput\":{\"fluid\":\"#c:sulfuric_acid\"},"
                + "\"ingredients\":[{\"item\":\"oritech:dubios_container\"}],\"results\":[{\"count\":8,\"id\":\"oritech:advanced_battery\"}],\"time\":200}");
        assertEquals(2, p.inputs.size());
        MachineRecipeReader.Stack fluid = only(p.inputs.get(1));
        assertEquals(MachineRecipeReader.Kind.FLUID_TAG, fluid.kind);
        assertEquals("c:sulfuric_acid", fluid.id);
        assertEquals(1000, fluid.amount);
        assertEquals(8, p.mainOutput().amount);
    }

    @Test
    void oritechFoundryEmptyFluidIsIgnored() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"oritech:foundry\",\"fluidInput\":{\"amount\":0,\"fluid\":\"minecraft:empty\"},"
                + "\"fluidOutputs\":[],\"ingredients\":[{\"item\":\"a:x\"},{\"item\":\"a:y\"}],\"results\":[{\"count\":1,\"id\":\"a:z\"}]}");
        assertEquals(2, p.inputs.size());
    }

    @Test
    void oritechRefineryFluidOutput() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"oritech:refinery\",\"fluidInput\":{\"fluid\":\"#c:biofuel\"},"
                + "\"fluidOutputs\":[{\"amount\":500,\"fluid\":\"oritech:still_diesel\"},{\"amount\":200,\"fluid\":\"oritech:still_naphtha\"}],"
                + "\"ingredients\":[{\"item\":\"oritech:clay_catalyst_beads\"}],\"results\":[],\"time\":80}");
        assertEquals(MachineRecipeReader.Kind.FLUID, p.mainOutput().kind);
        assertEquals("oritech:still_diesel", p.mainOutput().id);
        assertEquals(500, p.mainOutput().amount);
    }

    @Test
    void advancedAeReactionCountUnderHashKey() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"advanced_ae:reaction\",\"input_energy\":1300000,\"input_fluid\":{\"amount\":1000,"
                + "\"ingredient\":{\"fluid\":\"minecraft:water\"}},\"input_items\":[{\"amount\":64,\"ingredient\":{\"item\":\"ae2:certus_quartz_crystal\"}}],"
                + "\"output\":{\"#\":64,\"#t\":\"ae2:i\",\"id\":\"ae2:charged_certus_quartz_crystal\"}}");
        assertEquals(64, only(p.inputs.get(0)).amount);
        assertEquals(1000, only(p.inputs.get(1)).amount);
        assertEquals(MachineRecipeReader.Kind.FLUID, only(p.inputs.get(1)).kind);
        assertEquals(64, p.mainOutput().amount);
        assertEquals(MachineRecipeReader.Kind.ITEM, p.mainOutput().kind);
    }

    @Test
    void extendedAeCrystalAssembler() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"extendedae:crystal_assembler\",\"input_fluid\":{\"amount\":200,\"ingredient\":{\"fluid\":\"minecraft:water\"}},"
                + "\"input_items\":[{\"ingredient\":{\"item\":\"extendedae:entro_seed\"}},{\"ingredient\":{\"item\":\"ae2:fluix_block\"}}],"
                + "\"output\":{\"count\":1,\"id\":\"extendedae:entro_budding_mostly\"}}");
        assertEquals(3, p.inputs.size());
        assertEquals("extendedae:entro_budding_mostly", p.mainOutput().id);
    }

    @Test
    void powahAndJustDireThings() {
        assertEquals("powah:crystal_niotic", read("{\"type\":\"powah:energizing\",\"energy\":300000,\"ingredients\":[{\"tag\":\"c:gems/diamond\"}],"
                + "\"result\":{\"count\":1,\"id\":\"powah:crystal_niotic\"}}").mainOutput().id);
        MachineRecipeReader.Parsed goo = read("{\"type\":\"justdirethings:goospread_tag\",\"craftingDuration\":2400,\"id\":\"justdirethings:coal_block_t1\","
                + "\"input\":{\"tag\":\"c:storage_blocks/charcoal\"},\"output\":{\"Name\":\"justdirethings:raw_coal_t1_ore\",\"Properties\":{\"facing\":\"north\"}},\"tierRequirement\":1}");
        assertEquals(MachineRecipeReader.Kind.ITEM_TAG, only(goo.inputs.get(0)).kind);
        assertEquals("justdirethings:raw_coal_t1_ore", goo.mainOutput().id);
    }

    @Test
    void integratedDynamicsSqueezerNestedTagOutput() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"integrateddynamics:squeezer\",\"input_item\":{\"tag\":\"c:ores/mithril\"},"
                + "\"output_items\":[{\"tag\":{\"tag\":\"c:raw_materials/mithril\",\"count\":2}},{\"tag\":{\"tag\":\"c:raw_materials/mithril\"},\"chance\":0.75}],\"duration\":40}");
        assertEquals(MachineRecipeReader.Kind.ITEM_TAG, p.mainOutput().kind);
        assertEquals(2, p.mainOutput().amount);
        MachineRecipeReader.Parsed basin = read("{\"type\":\"integrateddynamics:drying_basin\",\"input_item\":{\"item\":\"minecraft:dirt\"},"
                + "\"fluid\":{\"id\":\"minecraft:water\",\"amount\":100},\"duration\":100,\"output_item\":{\"id\":\"minecraft:coarse_dirt\"}}");
        assertEquals(2, basin.inputs.size());
        assertEquals(MachineRecipeReader.Kind.FLUID, only(basin.inputs.get(1)).kind);
        assertEquals(100, only(basin.inputs.get(1)).amount);
    }

    @Test
    void moreMachinePressingThreeInputsAndStamperMold() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"mekmm:pressing\",\"primary_input\":{\"count\":1,\"item\":\"a:p\"},"
                + "\"secondary_input\":{\"count\":1,\"tag\":\"c:dusts/redstone\"},\"tertiary_input\":{\"count\":1,\"item\":\"a:t\"},"
                + "\"output\":{\"count\":1,\"id\":\"a:out\"}}");
        assertEquals(3, p.inputs.size());
        MachineRecipeReader.Parsed stamper = read("{\"type\":\"mekmm:stamper\",\"input\":{\"count\":1,\"item\":\"a:alloy\"},"
                + "\"mold\":{\"count\":1,\"item\":\"a:press\"},\"output\":{\"count\":1,\"id\":\"a:printed\"}}");
        assertEquals(1, stamper.inputs.size(), "mold is reusable");
    }

    @Test
    void theurgySizedIngredientsAndSolvent() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"theurgy:liquefaction\",\"category\":\"misc\",\"ingredient\":{\"tag\":\"c:logs/rowan\"},"
                + "\"result\":{\"type\":\"theurgy:item\",\"count\":1,\"id\":\"theurgy:alchemical_sulfur_rowan\"},"
                + "\"solvent\":{\"amount\":10,\"ingredient\":{\"fluid\":\"theurgy:sal_ammoniac\"}},\"time\":100}");
        assertEquals(2, p.inputs.size());
        assertEquals(MachineRecipeReader.Kind.FLUID, only(p.inputs.get(1)).kind);
        assertEquals(10, only(p.inputs.get(1)).amount);
        MachineRecipeReader.Parsed reform = read("{\"type\":\"theurgy:reformation\",\"mercuryFlux\":100,\"result\":{\"type\":\"theurgy:item\",\"count\":1,"
                + "\"id\":\"theurgy:alchemical_sulfur_quartz\"},\"sources\":[{\"count\":1,\"ingredient\":{\"tag\":\"theurgy:alchemical_sulfurs/gems/common\"}}],"
                + "\"target\":{\"item\":\"theurgy:alchemical_sulfur_quartz\"},\"time\":100}");
        assertEquals(1, reform.inputs.size(), "target stays on its pedestal");
    }

    @Test
    void productiveMetalworksCastIsConsumedOnlyWhenFlagged() {
        MachineRecipeReader.Parsed bucket = read("{\"type\":\"productivemetalworks:item_casting\",\"cast\":{\"item\":\"minecraft:bucket\"},\"consume_cast\":true,"
                + "\"fluid\":{\"amount\":1000,\"fluid\":\"oritech:still_biofuel\"},\"result\":{\"count\":1,\"id\":\"oritech:still_biofuel_bucket\"}}");
        assertEquals(2, bucket.inputs.size());
        MachineRecipeReader.Parsed block = read("{\"type\":\"productivemetalworks:block_casting\",\"cast\":[],\"consume_cast\":false,"
                + "\"fluid\":{\"amount\":810,\"fluid\":\"oritech:still_molten_adamant\"},\"result\":{\"count\":1,\"id\":\"oritech:adamant_block\"}}");
        assertEquals(1, block.inputs.size());
        MachineRecipeReader.Parsed melt = read("{\"type\":\"productivemetalworks:item_melting\",\"ingredient\":{\"item\":\"oritech:adamant_block\"},"
                + "\"result\":[{\"amount\":810,\"id\":\"oritech:still_molten_adamant\"}]}");
        assertEquals(MachineRecipeReader.Kind.FLUID, melt.mainOutput().kind, "id + amount is a fluid stack");
        assertEquals(810, melt.mainOutput().amount);
    }

    @Test
    void railcraftCrusherSingularIngredientArrayIsAlternatives() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"railcraft:crusher\",\"ingredient\":[{\"item\":\"railcraft:a\"},{\"item\":\"railcraft:b\"}],"
                + "\"outputs\":[{\"probability\":0.5,\"result\":{\"item\":\"railcraft:c\"}}]}");
        assertEquals(1, p.inputs.size());
        assertEquals(2, p.inputs.get(0).alternatives.size());
        assertNull(p.mainOutput(), "only a 50% output");
    }

    @Test
    void xycraftPercentChances() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"xycraft_machines:crusher\",\"ingredient\":{\"count\":1,\"tag\":\"c:cobblestones\"},"
                + "\"results\":[{\"chance\":100,\"result\":{\"count\":1,\"id\":\"minecraft:gravel\"}},{\"chance\":25,\"result\":{\"count\":1,\"id\":\"minecraft:flint\"}}]}");
        assertEquals("minecraft:gravel", p.mainOutput().id);
        assertEquals(0.25, p.outputs.get(1).chance, 1e-9);
    }

    @Test
    void ironsCauldronAndAdAstraFluidResult() {
        MachineRecipeReader.Parsed brew = read("{\"type\":\"irons_spellbooks:alchemist_cauldron_brew\",\"base_fluid\":{\"amount\":1000,\"id\":\"irons_spellbooks:rare_ink\"},"
                + "\"input\":{\"tag\":\"c:ingots/gold\"},\"results\":[{\"amount\":250,\"id\":\"irons_spellbooks:epic_ink\"}]}");
        assertEquals(2, brew.inputs.size());
        assertEquals(MachineRecipeReader.Kind.FLUID, only(brew.inputs.get(0)).kind);
        assertEquals(MachineRecipeReader.Kind.FLUID, brew.mainOutput().kind);
        MachineRecipeReader.Parsed cryo = read("{\"type\":\"ad_astra:cryo_freezing\",\"cookingtime\":120,\"energy\":40,\"ingredient\":{\"item\":\"minecraft:blue_ice\"},"
                + "\"result\":{\"amount\":10,\"id\":\"ad_astra:cryo_fuel\"}}");
        assertEquals(MachineRecipeReader.Kind.FLUID, cryo.mainOutput().kind);
        MachineRecipeReader.Parsed oxygen = read("{\"type\":\"ad_astra:oxygen_loading\",\"cookingtime\":1,\"energy\":30,\"input\":{\"type\":\"common_storage_lib_resources:base\","
                + "\"amount\":25,\"values\":{\"tag\":\"ad_astra:oxygen\"}},\"result\":{\"amount\":25,\"id\":\"ad_astra:oxygen\"}}");
        assertEquals(1, oxygen.inputs.size());
        assertEquals(25, only(oxygen.inputs.get(0)).amount);
    }

    @Test
    void extremeReactorsReprocessor() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"bigreactors:reprocessor\",\"fluid\":{\"amount\":1000,\"id\":\"bigreactors:cyanite\"},"
                + "\"result\":{\"count\":1,\"id\":\"bigreactors:ludicrite_ingot\"},\"waste\":{\"count\":2,\"ingredient\":{\"item\":\"bigreactors:blutonium_ingot\"}}}");
        assertEquals(2, p.inputs.size());
    }

    @Test
    void miAddonAndCreateAddon() {
        MachineRecipeReader.Parsed p = read("{\"type\":\"industrialization_overdrive:pyrolyse_oven\",\"duration\":160,\"eu\":8,"
                + "\"fluid_outputs\":[{\"amount\":1000,\"fluid\":\"modern_industrialization:creosote\"}],"
                + "\"item_inputs\":[{\"amount\":4,\"tag\":\"minecraft:logs_that_burn\"}],\"item_outputs\":[{\"amount\":5,\"item\":\"minecraft:charcoal\"}]}");
        assertEquals("minecraft:charcoal", p.mainOutput().id);
        assertEquals(4, only(p.inputs.get(0)).amount);
        MachineRecipeReader.Parsed infuse = read("{\"type\":\"create_enchantment_industry:infusing\",\"ingredients\":[{\"type\":\"neoforge:single\",\"amount\":250,"
                + "\"fluid\":\"create_dragons_plus:dragon_breath\"}],\"results\":[{\"amount\":750,\"id\":\"create_enchantment_industry:infused_dragon_breath\"}]}");
        assertEquals(MachineRecipeReader.Kind.FLUID, only(infuse.inputs.get(0)).kind);
        assertEquals(MachineRecipeReader.Kind.FLUID, infuse.mainOutput().kind);
        MachineRecipeReader.Parsed charging = read("{\"type\":\"createaddition:charging\",\"ingredients\":[{\"item\":\"minecraft:book\"}],"
                + "\"results\":[{\"components\":{\"minecraft:stored_enchantments\":{\"levels\":{\"minecraft:channeling\":1}}},\"id\":\"minecraft:enchanted_book\"}]}");
        assertTrue(charging.mainOutput().components);
        assertNotNull(charging.mainOutput().componentsJson);
    }

    @Test
    void itemGeneratingTypesAndExclusions() {
        assertTrue(MachineRecipeSpecs.isItemGenerating("botanypots:crop"));
        assertTrue(MachineRecipeSpecs.isItemGenerating("productivebees:advanced_beehive"));
        assertTrue(MachineRecipeSpecs.isItemGenerating("industrialforegoing:laser_drill_ore"));
        assertFalse(MachineRecipeSpecs.isItemGenerating("oritech:pulverizer"));
        assertNull(MachineRecipeSpecs.find("create:emptying"));
        assertNull(MachineRecipeSpecs.find("oritech:bio_generator"));
        assertTrue(MachineRecipeSpecs.find("create:filling").overlapsProjectEIntegration());
        assertFalse(MachineRecipeSpecs.find("createaddition:rolling").overlapsProjectEIntegration());
    }
}
