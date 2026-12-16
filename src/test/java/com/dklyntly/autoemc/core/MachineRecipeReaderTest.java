package com.dklyntly.autoemc.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MachineRecipeReaderTest {
    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static MachineRecipeReader.Parsed read(String text) {
        return MachineRecipeReader.read(json(text), null);
    }

    @Test
    void createProcessingWithFluidAndChanceOutputs() {
        MachineRecipeReader.Parsed parsed = read("{\"type\":\"create:mixing\",\"ingredients\":[{\"item\":\"minecraft:sugar\"},"
                + "{\"type\":\"fluid_stack\",\"fluid\":\"minecraft:water\",\"amount\":250}],"
                + "\"results\":[{\"id\":\"create:dough\",\"count\":2},{\"id\":\"create:wheat_flour\",\"chance\":0.25}]}");
        assertEquals(2, parsed.inputs.size());
        assertEquals(MachineRecipeReader.Kind.FLUID, parsed.inputs.get(1).alternatives.get(0).kind);
        assertEquals(250, parsed.inputs.get(1).alternatives.get(0).amount);
        assertEquals("create:dough", parsed.mainOutput().id);
        assertEquals(2, parsed.mainOutput().amount);
    }

    @Test
    void modernIndustrializationAmountsAndProbability() {
        MachineRecipeReader.Parsed parsed = read("{\"type\":\"extended_industrialization:alloy_smelter\",\"eu\":8,\"duration\":200,"
                + "\"item_inputs\":[{\"tag\":\"c:ingots/copper\",\"amount\":3},{\"item\":\"minecraft:diamond\",\"amount\":1,\"probability\":0.0}],"
                + "\"fluid_inputs\":[{\"fluid\":\"modern_industrialization:oxygen\",\"amount\":100}],"
                + "\"item_outputs\":[{\"item\":\"a:alloy\",\"amount\":4}]}");
        assertEquals(3, parsed.inputs.size());
        assertEquals(MachineRecipeReader.Kind.ITEM_TAG, parsed.inputs.get(0).alternatives.get(0).kind);
        assertEquals(3, parsed.inputs.get(0).alternatives.get(0).amount);
        assertEquals(0.0, parsed.inputs.get(1).alternatives.get(0).chance, "not consumed: the mapper must drop it");
        assertEquals(MachineRecipeReader.Kind.FLUID, parsed.inputs.get(2).alternatives.get(0).kind);
        assertEquals("a:alloy", parsed.mainOutput().id);
        assertEquals(4, parsed.mainOutput().amount);
    }

    @Test
    void sizedIngredientsAndNeoForgeFluidIngredient() {
        MachineRecipeReader.Parsed parsed = read("{\"type\":\"oritech:foundry\",\"ingredients\":[{\"ingredient\":{\"tag\":\"c:ingots/iron\"},\"count\":2}],"
                + "\"fluidInput\":{\"ingredient\":{\"tag\":\"c:lava\"},\"amount\":500},"
                + "\"results\":[{\"id\":\"oritech:steel_ingot\",\"count\":1}],\"fluidOutputs\":[]}");
        assertEquals(2, parsed.inputs.size());
        assertEquals(2, parsed.inputs.get(0).alternatives.get(0).amount);
        assertEquals(MachineRecipeReader.Kind.FLUID_TAG, parsed.inputs.get(1).alternatives.get(0).kind);
        assertEquals(500, parsed.inputs.get(1).alternatives.get(0).amount);
    }

    @Test
    void compoundIngredientIsOneSlotWithAlternatives() {
        MachineRecipeReader.Parsed parsed = read("{\"ingredient\":{\"type\":\"neoforge:compound\",\"children\":[{\"item\":\"a:x\"},{\"item\":\"a:y\"}]},"
                + "\"result\":{\"id\":\"a:z\"}}");
        assertEquals(1, parsed.inputs.size());
        assertEquals(2, parsed.inputs.get(0).alternatives.size());
    }

    @Test
    void blockStatesAndCatalysts() {
        MachineRecipeReader.Parsed parsed = read("{\"type\":\"justdirethings:goospread\",\"input\":{\"Name\":\"minecraft:iron_block\"},"
                + "\"output\":{\"Name\":\"justdirethings:raw_ferricore_ore\"},\"tool\":{\"item\":\"a:hammer\"}}");
        assertEquals(1, parsed.inputs.size());
        assertEquals("minecraft:iron_block", parsed.inputs.get(0).alternatives.get(0).id);
        assertEquals("justdirethings:raw_ferricore_ore", parsed.mainOutput().id);
    }

    @Test
    void chemicalsAreFlagged() {
        MachineRecipeReader.Parsed parsed = read("{\"type\":\"mekmm:x\",\"item_input\":{\"tag\":\"c:dusts/iron\",\"count\":1},"
                + "\"chemical_input\":{\"chemical\":\"mekanism:oxygen\",\"amount\":10},\"output\":{\"id\":\"a:b\",\"count\":1}}");
        assertTrue(parsed.usesChemicals());
    }

    @Test
    void stringOutputAndPattern() {
        MachineRecipeReader.Parsed parsed = read("{\"pattern\":[\"AA\"],\"key\":{\"A\":{\"item\":\"a:plate\"}},\"result\":\"a:thing\"}");
        assertEquals(2, parsed.inputs.size());
        assertEquals("a:thing", parsed.mainOutput().id);
    }

    @Test
    void customLayoutPaths() {
        MachineRecipeReader.Layout layout = MachineRecipeReader.Layout.of("input.item", "output");
        MachineRecipeReader.Parsed parsed = MachineRecipeReader.read(json("{\"input\":{\"item\":{\"item\":\"a:x\",\"count\":3},\"energy\":100},"
                + "\"output\":{\"id\":\"a:y\",\"count\":2}}"), layout);
        assertEquals(1, parsed.inputs.size());
        assertEquals(3, parsed.inputs.get(0).alternatives.get(0).amount);
    }
}
