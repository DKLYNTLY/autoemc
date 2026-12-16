package com.dklyntly.autoemc.storage;

import com.google.gson.*;
import net.neoforged.fml.loading.FMLPaths;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Fail-closed persistence. Ownership requires both identity and the recorded value. */
public class CustomEmcFileWriter {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path custom, manifest, journal;
    public CustomEmcFileWriter(Path custom, Path manifest) {
        this.custom = custom; this.manifest = manifest;
        this.journal = manifest.resolveSibling("emc-write.pending.json");
    }
    private static CustomEmcFileWriter defaults() {
        Path config = FMLPaths.CONFIGDIR.get();
        return new CustomEmcFileWriter(config.resolve("ProjectE/custom_emc.json"), config.resolve("autoemc/generated_entries.json"));
    }
    public static int mergeAndWrite(List<CustomEmcJsonEntry> incoming, Map<String, Long> retained) { return defaults().merge(incoming, retained); }
    public static Map<String, Long> readGeneratedValues() { return defaults().ownership(); }
    public static Map<String, Long> readCustomValues() { return defaults().customValues(); }
    public Map<String, Long> ownership() {
        recover();
        Map<String, Long> result = new TreeMap<>();
        if (!Files.exists(manifest)) return result;
        JsonElement root = read(manifest);
        if (root.isJsonArray()) return result; // Legacy IDs cannot prove ownership.
        if (!root.isJsonObject()) throw new IllegalStateException("Invalid EMC ownership manifest");
        root.getAsJsonObject().entrySet().forEach(e -> { if (!e.getValue().isJsonNull()) result.put(e.getKey(), exactLong(e.getValue())); });
        return result;
    }
    public Map<String, Long> customValues() {
        recover();
        Map<String, Long> values = new TreeMap<>();
        for (JsonElement entry : customRoot().getAsJsonArray("entries")) {
            JsonObject object = validEntry(entry); String key = EmcEntryKey.of(object);
            if (values.put(key, exactLong(object.get("emc"))) != null) throw new IllegalStateException("Duplicate custom EMC entry: " + key);
        }
        return values;
    }
    public int merge(List<CustomEmcJsonEntry> incoming, Map<String, Long> retained) {
        recover(); JsonObject root = customRoot();
        JsonElement previousCustom = Files.exists(custom) ? root.deepCopy() : JsonNull.INSTANCE;
        JsonElement previousManifest = Files.exists(manifest) ? read(manifest) : JsonNull.INSTANCE;
        Map<String, Long> before = ownership(), after = new TreeMap<>();
        Map<String, JsonObject> entries = new LinkedHashMap<>(); Set<String> manual = new HashSet<>();
        int changed = 0;
        for (JsonElement element : root.getAsJsonArray("entries")) {
            JsonObject entry = validEntry(element); String key = EmcEntryKey.of(entry); long value = exactLong(entry.get("emc"));
            if (entries.containsKey(key)) throw new IllegalStateException("Duplicate EMC entry: " + key);
            boolean ours = Objects.equals(before.get(key), value);
            if (!ours) manual.add(key);
            if (ours && !retained.containsKey(key)) { changed++; continue; }
            entries.put(key, entry); if (ours) after.put(key, value);
        }
        for (CustomEmcJsonEntry incomingEntry : incoming) {
            String key = incomingEntry.item; if (manual.contains(key)) continue;
            JsonObject existing = entries.get(key);
            if (existing == null || exactLong(existing.get("emc")) != incomingEntry.emc) {
                JsonObject replacement = existing == null ? EmcEntryKey.identity(key) : existing.deepCopy();
                replacement.addProperty("emc", incomingEntry.emc); validEntry(replacement);
                entries.put(key, replacement); changed++;
            }
            after.put(key, incomingEntry.emc);
        }
        if (changed == 0 && before.equals(after)) return 0;
        JsonArray array = new JsonArray(); entries.values().forEach(array::add); root.add("entries", array);
        JsonObject transaction = new JsonObject(); transaction.add("custom", root); transaction.add("manifest", GSON.toJsonTree(after));
        transaction.add("beforeCustom", previousCustom); transaction.add("beforeManifest", previousManifest);
        try {
            if (!matchesDisk(custom, previousCustom) || !matchesDisk(manifest, previousManifest))
                throw new IllegalStateException("EMC files changed during merge; refusing to overwrite edits");
            backup(custom); backup(manifest);
            // A durable journal contains the complete pair. Recovery finishes either interrupted move.
            atomicWrite(journal, transaction); commit(transaction);
        } catch (IOException e) { throw new IllegalStateException("EMC write failed; scan incomplete; backups retained", e); }
        return changed;
    }
    private void commit(JsonObject transaction) throws IOException {
        atomicWrite(custom, transaction.get("custom")); atomicWrite(manifest, transaction.get("manifest"));
        Path pregenerated = custom.resolveSibling("pregenerated_emc.json");
        if (Files.exists(pregenerated)) Files.move(pregenerated, custom.resolveSibling("pregenerated_emc.autoemc-stale.json"), StandardCopyOption.REPLACE_EXISTING);
        Files.delete(journal);
    }
    private void recover() {
        if (!Files.exists(journal)) return;
        JsonElement saved = read(journal);
        if (!saved.isJsonObject() || !saved.getAsJsonObject().has("custom") || !saved.getAsJsonObject().has("manifest")) throw new IllegalStateException("Invalid pending EMC transaction; restore backups");
        JsonObject transaction = saved.getAsJsonObject();
        if (!transaction.has("beforeCustom") || !transaction.has("beforeManifest")
                || (!matchesDisk(custom, transaction.get("beforeCustom")) && !matchesDisk(custom, transaction.get("custom")))
                || (!matchesDisk(manifest, transaction.get("beforeManifest")) && !matchesDisk(manifest, transaction.get("manifest"))))
            throw new IllegalStateException("EMC files were edited after an interrupted write; restore or reconcile the backups before rescanning");
        try { commit(transaction); } catch (IOException e) { throw new IllegalStateException("Unable to recover pending EMC transaction", e); }
    }
    private static boolean matchesDisk(Path path, JsonElement expected) {
        if (!Files.exists(path)) return expected.isJsonNull();
        return EmcEntryKey.canonical(read(path)).equals(EmcEntryKey.canonical(expected));
    }
    protected void atomicWrite(Path path, JsonElement value) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent()); Path staged = Files.createTempFile(path.toAbsolutePath().getParent(), "autoemc-", ".tmp");
        try {
            Files.writeString(staged, GSON.toJson(value), StandardCharsets.UTF_8);
            try (var channel = java.nio.channels.FileChannel.open(staged, StandardOpenOption.WRITE)) { channel.force(true); }
            try { Files.move(staged, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException e) { Files.move(staged, path, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(staged); }
    }
    private static void backup(Path path) throws IOException {
        if (Files.exists(path)) Files.copy(path, path.resolveSibling(path.getFileName() + ".autoemc-backup"), StandardCopyOption.REPLACE_EXISTING);
    }
    private JsonObject customRoot() {
        if (!Files.exists(custom)) { JsonObject root = new JsonObject(); root.add("entries", new JsonArray()); return root; }
        JsonElement root = read(custom);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("entries") || !root.getAsJsonObject().get("entries").isJsonArray()) throw new IllegalStateException("Malformed custom_emc.json; no EMC files changed");
        return root.getAsJsonObject();
    }
    private static JsonObject validEntry(JsonElement entry) {
        if (!entry.isJsonObject()) throw new IllegalStateException("Malformed EMC entry");
        JsonObject object = entry.getAsJsonObject(); EmcEntryKey.of(object);
        if (!object.has("emc") || exactLong(object.get("emc")) < 0) throw new IllegalStateException("Invalid EMC amount");
        return object;
    }
    private static long exactLong(JsonElement value) {
        try { return new java.math.BigDecimal(value.getAsString()).longValueExact(); }
        catch (RuntimeException e) { throw new IllegalStateException("Invalid integer EMC amount", e); }
    }
    private static JsonElement read(Path path) {
        try { return JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)); }
        catch (IOException | RuntimeException e) { throw new IllegalStateException("Unable to read " + path + "; no EMC files changed", e); }
    }
}
