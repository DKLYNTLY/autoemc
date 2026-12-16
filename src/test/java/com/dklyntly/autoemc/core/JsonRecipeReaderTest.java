package com.dklyntly.autoemc.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JsonRecipeReaderTest {
    @SuppressWarnings("deprecation")
    private static JsonObject json(String text) {
        return new JsonParser().parse(text).getAsJsonObject();
    }

    @Test
    void readsScorchedGunsMechanicalPress() {
        JsonRecipeReader.Parsed parsed = JsonRecipeReader.read(json("{\"type\":\"scguns:mechanical_pressing\",\"processingTime\":200,"
                + "\"ingredients\":[{\"item\":\"minecraft:slime_ball\"},{\"item\":\"minecraft:charcoal\"},{\"tag\":\"forge:ingots/brass\",\"count\":2}],"
                + "\"mold\":{\"item\":\"scguns:disc_mold\"},\"result\":{\"item\":\"minecraft:music_disc_relic\",\"count\":1}}"));
        assertEquals("minecraft:music_disc_relic", parsed.output);
        assertEquals(3, parsed.slots.size(), "mold is a catalyst and is skipped");
        assertTrue(parsed.slots.get(2).get(0).tag);
        assertEquals(2, parsed.slots.get(2).get(0).count);
    }

    @Test
    void readsNamedSlotsAndNestedIngredients() {
        JsonRecipeReader.Parsed parsed = JsonRecipeReader.read(json("{\"ingredients\":{\"gun_grip\":{\"item\":\"a:grip\"},"
                + "\"blueprint\":{\"item\":\"a:bp\"},\"barrel\":[{\"item\":\"a:b1\"},{\"item\":\"a:b2\"}]},"
                + "\"results\":[{\"fluid\":\"a:f\"},{\"item\":\"a:gun\",\"count\":2}]}"));
        assertEquals("a:gun", parsed.output);
        assertEquals(2, parsed.outputCount);
        assertEquals(2, parsed.slots.size());
        assertEquals(2, parsed.slots.get(1).size());
    }

    @Test
    void readsShapedPattern() {
        JsonRecipeReader.Parsed parsed = JsonRecipeReader.read(json("{\"pattern\":[\"XX\",\"X \"],\"key\":{\"X\":{\"tag\":\"c:ingots/iron\"}},"
                + "\"result\":{\"id\":\"a:thing\"}}"));
        assertEquals(3, parsed.slots.size());
    }
}
