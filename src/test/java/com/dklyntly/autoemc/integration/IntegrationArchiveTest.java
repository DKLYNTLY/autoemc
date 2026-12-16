package com.dklyntly.autoemc.integration;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class IntegrationArchiveTest {
    @Test void fullArchiveIsVerifiedAndIndexedWithoutLoadingOptionalMods() throws Exception {
        IntegrationArchive archive = new IntegrationArchive(); var mappers = archive.mappers();
        assertEquals(PENDING_MAPPER_COUNT, mappers.size(), "All upstream mapper annotations must be indexed");
        var report = java.nio.file.Path.of("build/reports/autoemc/inventory.json");
        java.nio.file.Files.createDirectories(report.getParent());
        java.nio.file.Files.writeString(report, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(mappers));
        Set<String> names = new HashSet<>(); mappers.forEach(mapper -> assertTrue(names.add(mapper.className())));
        assertTrue(mappers.stream().anyMatch(IntegrationArchive.Mapper::custom));
        for (String addon : List.of("Create", "IceAndFireCE", "ImmersiveEngineering", "ModernIndustrialization", "IndustrialUpgrade", "Chipped", "CustomMachinery", "PneumaticCraft", "WootRevived",
                "AstralSorcery", "ElementalCraft", "Alchemistry")) {
            assertTrue(mappers.stream().anyMatch(m -> m.className().contains(addon)), addon);
        }
        assertTrue(mappers.stream().allMatch(m -> !m.requiredMods().isEmpty()));
    }
    @Test void defaultsComeFrom840RatherThanMixedVersionData() {
        var defaults = BundledIntegrationDefaults.baselines();
        assertTrue(defaults.contains("allthemodium:vibranium_ingot=245600"));
        assertTrue(defaults.contains("allthemodium:unobtainium_ingot=491200"));
        assertTrue(defaults.contains("#c:ingots/cobalt=412"));
        // Added by 8.4.0's Astral Sorcery, Alchemistry and Elemental Craft ports.
        assertTrue(defaults.contains("astralsorcery:rock_crystal=256"));
        assertTrue(defaults.contains("#c:ingots/lithium=312"));
        assertTrue(defaults.contains("elementalcraft:inert_crystal=8"));
        assertEquals(175, defaults.size());
        assertFalse(defaults.stream().anyMatch(s -> s.startsWith("#forge:")));
    }
}
