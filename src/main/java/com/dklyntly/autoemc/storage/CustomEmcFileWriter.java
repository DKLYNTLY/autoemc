package com.dklyntly.autoemc.storage;

import com.dklyntly.autoemc.AutoEMC;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Writes AutoEMC entries into ProjectE's custom_emc.json.
 *
 * Ownership is exact: an entry belongs to AutoEMC only while custom_emc.json still holds
 * precisely the value recorded in config/autoemc/generated_entries.json. As soon as a
 * player, a pack author or /projecte setemc changes it, it is a manual value and AutoEMC
 * never touches it again (not on restart, not on /autoemc rescan).
 *
 * Fails closed: if custom_emc.json exists but cannot be read, nothing is written.
 */
public class CustomEmcFileWriter {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type SET_TYPE = new TypeToken<TreeSet<String>>() { }.getType();
    private static final Type VALUE_MAP_TYPE = new TypeToken<TreeMap<String, Long>>() { }.getType();

    private static final Path CUSTOM_EMC_FILE =
            FMLPaths.CONFIGDIR.get().resolve("ProjectE").resolve("custom_emc.json");
    private static final Path CUSTOM_EMC_BACKUP_FILE =
            FMLPaths.CONFIGDIR.get().resolve("autoemc").resolve("custom_emc.backup.json");
    private static final Path GENERATED_ENTRIES_FILE =
            FMLPaths.CONFIGDIR.get().resolve("autoemc").resolve("generated_entries.json");
    private static final Path PREVIOUS_GENERATED_ENTRIES_FILE =
            FMLPaths.CONFIGDIR.get().resolve("autoemc").resolve("generated_entries.previous.json");
    private static final Path PROJECTE_PREGENERATED_EMC_FILE =
            FMLPaths.CONFIGDIR.get().resolve("ProjectE").resolve("pregenerated_emc.json");
    private static final Path STALE_PROJECTE_PREGENERATED_EMC_FILE =
            FMLPaths.CONFIGDIR.get().resolve("ProjectE").resolve("pregenerated_emc.autoemc-stale.json");

    private CustomEmcFileWriter() {
    }

    /**
     * Replaces AutoEMC's entries with {@code incoming}. Owned entries that are not in
     * {@code incoming} are removed (this is how values written by older versions are
     * repaired). Manual entries are never changed. Returns how many entries changed.
     */
    public static int mergeAndWrite(List<CustomEmcJsonEntry> incoming) {
        CustomEmcJsonFile file = readCustomFile();
        Map<String, Long> ownedBefore = normalizeGeneratedValues(readGeneratedValues());
        Map<String, Long> ownedAfter = new TreeMap<String, Long>();
        Map<String, Long> previousOwnedValues = new TreeMap<String, Long>();
        int changed = 0;

        Map<String, CustomEmcJsonEntry> byItem = new LinkedHashMap<String, CustomEmcJsonEntry>();
        for (CustomEmcJsonEntry entry : file.entries) {
            if (entry == null || entry.item == null) {
                continue;
            }
            String id = normalizeDefaultDamageId(entry.item);
            if (isOwned(ownedBefore, id, entry.emc)) {
                // Ours: drop it here; it is added back below if this scan produced it again.
                previousOwnedValues.put(id, entry.emc);
                continue;
            }
            byItem.put(entry.item, entry);
        }

        if (incoming != null) {
            for (CustomEmcJsonEntry entry : incoming) {
                if (entry == null || entry.item == null || entry.emc <= 0) {
                    continue;
                }
                String id = normalizeDefaultDamageId(entry.item);
                if (byItem.containsKey(id) || byItem.containsKey(entry.item)) {
                    continue; // manual value wins
                }
                byItem.put(id, new CustomEmcJsonEntry(id, entry.emc));
                ownedAfter.put(id, entry.emc);
            }
        }

        for (Map.Entry<String, Long> entry : ownedAfter.entrySet()) {
            Long before = previousOwnedValues.get(entry.getKey());
            if (before == null || before.longValue() != entry.getValue().longValue()) {
                changed++;
            }
        }
        for (String id : previousOwnedValues.keySet()) {
            if (!ownedAfter.containsKey(id)) {
                changed++;
            }
        }

        boolean ownershipChanged = !ownedBefore.equals(ownedAfter);
        if (changed == 0 && !ownershipChanged) {
            return 0;
        }

        try {
            Files.createDirectories(GENERATED_ENTRIES_FILE.getParent());
            if (Files.exists(GENERATED_ENTRIES_FILE)) {
                Files.copy(GENERATED_ENTRIES_FILE, PREVIOUS_GENERATED_ENTRIES_FILE, StandardCopyOption.REPLACE_EXISTING);
            }
            if (changed > 0) {
                if (Files.exists(CUSTOM_EMC_FILE)) {
                    Files.copy(CUSTOM_EMC_FILE, CUSTOM_EMC_BACKUP_FILE, StandardCopyOption.REPLACE_EXISTING);
                }
                file.entries = new ArrayList<CustomEmcJsonEntry>(byItem.values());
                Files.createDirectories(CUSTOM_EMC_FILE.getParent());
                writeAtomically(CUSTOM_EMC_FILE, GSON.toJson(file));
                invalidateProjectEPregeneratedEmc();
            }
            writeAtomically(GENERATED_ENTRIES_FILE, GSON.toJson(new TreeMap<String, Long>(ownedAfter), VALUE_MAP_TYPE));
        } catch (IOException error) {
            AutoEMC.LOGGER.error("AutoEMC: failed to write generated EMC data.", error);
            return 0;
        }

        return changed;
    }

    /** Removes every AutoEMC-owned entry; manual entries stay. */
    public static int clearOwned() {
        return mergeAndWrite(new ArrayList<CustomEmcJsonEntry>());
    }

    private static boolean isOwned(Map<String, Long> owned, String id, long value) {
        if (!owned.containsKey(id)) {
            return false;
        }
        Long recorded = owned.get(id);
        // Very old versions stored only ids; those entries are treated as ours once.
        return recorded == null || recorded.longValue() == value;
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path temp = target.resolveSibling(target.getFileName().toString() + ".autoemc-tmp");
        Files.write(temp, content.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicFailed) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void invalidateProjectEPregeneratedEmc() {
        if (!Files.exists(PROJECTE_PREGENERATED_EMC_FILE)) {
            return;
        }

        try {
            Files.move(PROJECTE_PREGENERATED_EMC_FILE, STALE_PROJECTE_PREGENERATED_EMC_FILE,
                    StandardCopyOption.REPLACE_EXISTING);
            AutoEMC.LOGGER.info("AutoEMC: moved stale ProjectE pregenerated_emc.json aside so custom EMC values can load on next restart.");
        } catch (IOException error) {
            AutoEMC.LOGGER.warn("AutoEMC: could not move ProjectE pregenerated_emc.json. ProjectE may keep ignoring custom_emc.json while pregeneration is enabled.", error);
        }
    }

    /** Item id -> value currently written in custom_emc.json (manual and AutoEMC entries). */
    public static Map<String, Long> readCustomValues() {
        Map<String, Long> result = new TreeMap<String, Long>();
        for (CustomEmcJsonEntry entry : readCustomFile().entries) {
            if (entry != null && entry.item != null) {
                result.put(normalizeDefaultDamageId(entry.item), entry.emc);
            }
        }
        return result;
    }

    /** custom_emc.json values that are not AutoEMC's (player, pack author, /projecte setemc). */
    public static Map<String, Long> readManualValues() {
        Map<String, Long> owned = normalizeGeneratedValues(readGeneratedValues());
        Map<String, Long> manual = new TreeMap<String, Long>();
        for (Map.Entry<String, Long> entry : readCustomValues().entrySet()) {
            if (!isOwned(owned, entry.getKey(), entry.getValue())) {
                manual.put(entry.getKey(), entry.getValue());
            }
        }
        return manual;
    }

    public static Map<String, Long> readGeneratedValues() {
        if (!Files.exists(GENERATED_ENTRIES_FILE)) {
            return new TreeMap<String, Long>();
        }

        try (Reader reader = Files.newBufferedReader(GENERATED_ENTRIES_FILE)) {
            JsonElement root = GSON.fromJson(reader, JsonElement.class);
            Map<String, Long> result = new TreeMap<String, Long>();

            if (root == null || root.isJsonNull()) {
                return result;
            }

            if (root.isJsonArray()) {
                TreeSet<String> ids = GSON.fromJson(root, SET_TYPE);
                if (ids != null) {
                    for (String id : ids) {
                        result.put(id, null);
                    }
                }
                return result;
            }

            if (root.isJsonObject()) {
                JsonObject object = root.getAsJsonObject();
                for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
                    JsonElement value = entry.getValue();
                    result.put(entry.getKey(), value == null || value.isJsonNull()
                            ? null
                            : value.getAsLong());
                }
            }

            return result;
        } catch (RuntimeException | IOException error) {
            AutoEMC.LOGGER.warn("AutoEMC: unable to read generated_entries.json; treating all current custom EMC as manual.", error);
            return new TreeMap<String, Long>();
        }
    }

    private static String normalizeDefaultDamageId(String itemId) {
        if (itemId != null && itemId.endsWith("{Damage:0}")) {
            return itemId.substring(0, itemId.length() - "{Damage:0}".length());
        }
        return itemId;
    }

    private static Map<String, Long> normalizeGeneratedValues(Map<String, Long> values) {
        Map<String, Long> normalized = new TreeMap<String, Long>();
        if (values == null) {
            return normalized;
        }
        for (Map.Entry<String, Long> entry : values.entrySet()) {
            normalized.put(normalizeDefaultDamageId(entry.getKey()), entry.getValue());
        }
        return normalized;
    }

    private static CustomEmcJsonFile readCustomFile() {
        if (!Files.exists(CUSTOM_EMC_FILE)) {
            return new CustomEmcJsonFile();
        }

        try (Reader reader = Files.newBufferedReader(CUSTOM_EMC_FILE)) {
            CustomEmcJsonFile file = GSON.fromJson(reader, CustomEmcJsonFile.class);
            if (file == null) {
                return new CustomEmcJsonFile();
            }
            if (file.entries == null) {
                file.entries = new ArrayList<CustomEmcJsonEntry>();
            }
            return file;
        } catch (IOException | RuntimeException error) {
            // Never replace a file we could not read: that would delete the player's manual values.
            throw new IllegalStateException("custom_emc.json could not be read; AutoEMC will not write anything until it is fixed", error);
        }
    }

}
