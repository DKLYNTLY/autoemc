package com.dklyntly.autoemc.storage;

import com.google.gson.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CustomEmcFileWriterTest {
    @TempDir Path dir;
    Path custom, manifest;
    CustomEmcFileWriter writer;
    @BeforeEach void setup() { custom = dir.resolve("custom.json"); manifest = dir.resolve("generated.json"); writer = new CustomEmcFileWriter(custom, manifest); }
    void existing(long current, long recorded) throws Exception {
        Files.writeString(custom, "{\"comment\":\"keep me\",\"entries\":[{\"id\":\"minecraft:diamond\",\"emc\":" + current + "}]}");
        Files.writeString(manifest, "{\"minecraft:diamond\":" + recorded + "}");
    }
    @Test void manualEditIsNeitherDeletedNorOverwritten() throws Exception {
        existing(8192, 8);
        writer.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 16)), Map.of());
        assertEquals(8192L, writer.customValues().get("minecraft:diamond")); assertTrue(writer.ownership().isEmpty());
        assertEquals("keep me", JsonParser.parseString(Files.readString(custom)).getAsJsonObject().get("comment").getAsString());
    }
    @Test void ownedEntryMayBeRecalculated() throws Exception {
        existing(8, 8); assertEquals(1, writer.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 8192)), Map.of("minecraft:diamond", 8L)));
        assertEquals(8192L, writer.ownership().get("minecraft:diamond"));
    }
    @Test void onlyMatchingOwnedEntryIsRemoved() throws Exception {
        existing(8, 8); writer.merge(List.of(), Map.of()); assertTrue(writer.customValues().isEmpty());
    }
    @Test void foreignEntrySurvivesFallback() throws Exception {
        Files.writeString(custom, "{\"entries\":[{\"id\":\"minecraft:diamond\",\"emc\":8192}]}");
        assertEquals(0, writer.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 8)), Map.of()));
        assertEquals(8192L, writer.customValues().get("minecraft:diamond"));
    }
    @Test void explicitZeroSurvives() throws Exception {
        existing(0, 8); writer.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 8192)), Map.of());
        assertEquals(0L, writer.customValues().get("minecraft:diamond"));
    }
    @Test void malformedInputNeverGetsReplaced() throws Exception {
        Files.writeString(custom, "{bad json");
        assertThrows(IllegalStateException.class, () -> writer.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 8)), Map.of()));
        assertEquals("{bad json", Files.readString(custom)); assertFalse(Files.exists(manifest));
    }
    @Test void malformedOwnershipFailsClosed() throws Exception {
        Files.writeString(manifest, "{broken"); assertThrows(IllegalStateException.class, writer::ownership);
    }
    @Test void invalidAmountsFailClosed() throws Exception {
        for (String amount : List.of("-1", "1.5", "9223372036854775808")) {
            Files.writeString(custom, "{\"entries\":[{\"id\":\"minecraft:diamond\",\"emc\":" + amount + "}]}");
            assertThrows(IllegalStateException.class, writer::customValues);
        }
    }
    @Test void legacyManifestCannotClaimManualValues() throws Exception {
        existing(8192, 8); Files.writeString(manifest, "[\"minecraft:diamond\"]");
        writer.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 8)), Map.of()); assertEquals(8192L, writer.customValues().get("minecraft:diamond"));
    }
    @Test void componentVariantsKeepSeparateOwnership() throws Exception {
        String a = EmcEntryKey.of(JsonParser.parseString("{\"id\":\"minecraft:potion\",\"data\":{\"minecraft:potion_contents\":{\"potion\":\"minecraft:healing\"}}}").getAsJsonObject());
        String b = EmcEntryKey.of(JsonParser.parseString("{\"id\":\"minecraft:potion\",\"data\":{\"minecraft:potion_contents\":{\"potion\":\"minecraft:water\"}}}").getAsJsonObject());
        writer.merge(List.of(new CustomEmcJsonEntry(a, 64), new CustomEmcJsonEntry(b, 1)), Map.of());
        assertEquals(Map.of(a, 64L, b, 1L), writer.customValues()); assertEquals(writer.customValues(), writer.ownership());
    }
    @Test void entryMetadataAndEmptyComponentsCannotHideManualZero() throws Exception {
        Files.writeString(custom, "{\"entries\":[{\"type\":\"projecte:item\",\"id\":\"minecraft:diamond\",\"data\":{},\"comment\":\"manual zero\",\"emc\":0}]}");
        String before = Files.readString(custom);
        assertEquals(0L, writer.customValues().get("minecraft:diamond"));
        assertEquals(0, writer.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 8)), Map.of()));
        assertEquals(before, Files.readString(custom));
    }
    @Test void interruptedPairIsRecoveredFromJournal() throws Exception {
        existing(8, 8);
        CustomEmcFileWriter interrupted = new CustomEmcFileWriter(custom, manifest) {
            @Override protected void atomicWrite(Path path, JsonElement value) throws IOException {
                if (path.equals(manifest)) throw new IOException("simulated manifest failure"); super.atomicWrite(path, value);
            }
        };
        assertThrows(IllegalStateException.class, () -> interrupted.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 8192)), Map.of("minecraft:diamond", 8L)));
        assertTrue(Files.exists(dir.resolve("emc-write.pending.json")));
        assertEquals(8192L, writer.ownership().get("minecraft:diamond")); assertEquals(writer.ownership(), writer.customValues());
        assertTrue(Files.exists(dir.resolve("custom.json.autoemc-backup"))); assertFalse(Files.exists(dir.resolve("emc-write.pending.json")));
    }
    @Test void stagingFailureLeavesOriginalFilesUntouched() throws Exception {
        existing(8, 8); String before = Files.readString(custom);
        CustomEmcFileWriter failing = new CustomEmcFileWriter(custom, manifest) {
            @Override protected void atomicWrite(Path path, JsonElement value) throws IOException { throw new IOException("simulated disk full"); }
        };
        assertThrows(IllegalStateException.class, () -> failing.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 8192)), Map.of("minecraft:diamond", 8L)));
        assertEquals(before, Files.readString(custom)); assertEquals(8L, writer.ownership().get("minecraft:diamond"));
    }
    @Test void recoveryRefusesToOverwriteEditsMadeAfterAnInterruptedWrite() throws Exception {
        existing(8, 8);
        CustomEmcFileWriter interrupted = new CustomEmcFileWriter(custom, manifest) {
            @Override protected void atomicWrite(Path path, JsonElement value) throws IOException {
                if (path.equals(manifest)) throw new IOException("simulated failure"); super.atomicWrite(path, value);
            }
        };
        assertThrows(IllegalStateException.class, () -> interrupted.merge(List.of(new CustomEmcJsonEntry("minecraft:diamond", 8192)), Map.of("minecraft:diamond", 8L)));
        Files.writeString(custom, "{\"entries\":[{\"id\":\"minecraft:diamond\",\"emc\":9999}]}");
        assertThrows(IllegalStateException.class, writer::ownership);
        assertTrue(Files.readString(custom).contains("9999"));
    }
}
