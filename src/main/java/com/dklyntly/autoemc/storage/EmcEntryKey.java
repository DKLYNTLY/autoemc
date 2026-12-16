package com.dklyntly.autoemc.storage;

import com.google.gson.*;
import java.util.TreeMap;

/** Stable identity includes every component; EMC is not identity. */
public final class EmcEntryKey {
    private EmcEntryKey() {}
    public static String of(JsonObject entry) {
        // Match ProjectE's NSSItem codec: auxiliary metadata is preserved in the file, not identity.
        JsonObject identity = new JsonObject();
        if (entry.has("id")) identity.add("id", entry.get("id").deepCopy());
        else if (entry.has("item")) identity.add("id", entry.get("item").deepCopy());
        if (entry.has("tag")) identity.add("tag", entry.get("tag").deepCopy());
        if (entry.has("data") && (!entry.get("data").isJsonObject() || entry.getAsJsonObject("data").size() > 0))
            identity.add("data", entry.get("data").deepCopy());
        if (!identity.has("id") && !identity.has("tag")) throw new IllegalArgumentException("EMC entry has no identity");
        if (identity.has("id") && identity.has("tag")) throw new IllegalArgumentException("EMC entry has ambiguous identity");
        if (identity.size() == 1 && identity.has("id")) return identity.get("id").getAsString();
        return canonical(identity).toString();
    }
    public static JsonObject identity(String key) {
        if (key.startsWith("{")) return JsonParser.parseString(key).getAsJsonObject();
        JsonObject result = new JsonObject(); result.addProperty("id", key); return result;
    }
    public static JsonElement canonical(JsonElement element) {
        if (element.isJsonObject()) {
            TreeMap<String, JsonElement> members = new TreeMap<>();
            element.getAsJsonObject().entrySet().forEach(e -> members.put(e.getKey(), e.getValue()));
            JsonObject sorted = new JsonObject();
            members.forEach((key, value) -> sorted.add(key, canonical(value))); return sorted;
        }
        if (element.isJsonArray()) {
            JsonArray sorted = new JsonArray(); element.getAsJsonArray().forEach(e -> sorted.add(canonical(e))); return sorted;
        }
        return element.deepCopy();
    }
}
