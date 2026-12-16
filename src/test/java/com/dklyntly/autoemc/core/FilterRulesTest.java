package com.dklyntly.autoemc.core;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class FilterRulesTest {
    @Test
    void matchesModsTagsGlobsAndFragments() {
        FilterRules rules = FilterRules.parse(List.of("@chaos_persists", "#forge:ingots/tin", "minecraft:*_spawn_egg", "creative"));
        FilterRules.TagLookup tags = id -> id.equals("mod:tin_ingot") ? List.of("c:ingots/tin") : List.of();
        assertTrue(rules.matchesItem("chaos_persists:anything", tags));
        assertTrue(rules.matchesItem("mod:tin_ingot", tags));
        assertTrue(rules.matchesItem("minecraft:zombie_spawn_egg", tags));
        assertTrue(rules.matchesItem("mod:creative_battery", tags));
        assertFalse(rules.matchesItem("mod:copper_ingot", tags));
        assertTrue(rules.matchesItem("{\"id\":\"chaos_persists:x\",\"data\":{}}", tags));
    }

    @Test
    void recipeTypes() {
        FilterRules rules = FilterRules.parse(List.of("type:create:sequenced_*", "@scguns"));
        assertTrue(rules.matchesRecipe("create:foo", "create:sequenced_assembly"));
        assertTrue(rules.matchesRecipe("scguns:bar", "minecraft:crafting"));
        assertFalse(rules.matchesRecipe("create:foo", "create:pressing"));
    }

    @Test
    void forgeAndCommonTagsAreAliases() {
        assertEquals("c:ingots/iron", TagAliases.canonical("#forge:ingots/iron"));
        assertEquals("c:cobblestones", TagAliases.canonical("forge:cobblestone"));
        assertEquals(List.of("c:cobblestones", "forge:cobblestone"), TagAliases.candidates("#forge:cobblestone", true));
        assertEquals(List.of("forge:cobblestone", "c:cobblestones"), TagAliases.candidates("#c:cobblestones", false));
    }
}
