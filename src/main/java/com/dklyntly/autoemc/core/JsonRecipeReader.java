package com.dklyntly.autoemc.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Best-effort reader for machine recipes that do not expose their inputs
 * through Minecraft's normal recipe interface (CurseForge request: Scorched
 * Guns 2 stamping press and macerator). It reads the recipe's JSON and looks
 * for the usual field names mods use. Only plain gson calls that exist in the
 * gson versions shipped with 1.16.5 through 1.21.1 are used.
 */
public final class JsonRecipeReader {

    public static final class Ref {
        public final boolean tag;
        public final String id;
        public final double count;

        Ref(boolean tag, String id, double count) {
            this.tag = tag;
            this.id = id.toLowerCase(Locale.ROOT);
            this.count = count <= 0 ? 1 : count;
        }

        @Override
        public String toString() {
            return (count == 1 ? "" : CoreRecipe.fmt(count) + "x ") + (tag ? "#" : "") + id;
        }
    }

    public static final class Parsed {
        public String output;
        public double outputCount = 1;
        /** Each slot lists alternatives. */
        public final List<List<Ref>> slots = new ArrayList<List<Ref>>();
    }

    private static final List<String> OUTPUT_KEYS = Arrays.asList("result", "results", "output", "outputs", "product", "products");
    private static final List<String> INPUT_KEYS = Arrays.asList("ingredients", "ingredient", "inputs", "input", "items",
            "base", "addition", "additions", "material", "materials");
    /** Present in many machine recipes but never consumed. */
    private static final Set<String> CATALYST_KEYS = new HashSet<String>(Arrays.asList(
            "mold", "mould", "blueprint", "tool", "catalyst", "die", "press", "cast", "template_reusable"));

    private JsonRecipeReader() {
    }

    /** Returns null when nothing usable was found. */
    public static Parsed read(JsonObject json) {
        if (json == null) return null;
        Parsed parsed = new Parsed();
        for (String key : OUTPUT_KEYS) {
            if (json.has(key) && readOutput(json.get(key), parsed)) break;
        }
        if (parsed.output == null) return null;

        if (json.has("pattern") && json.has("key") && json.get("key").isJsonObject()) {
            readShaped(json, parsed);
        }
        for (String key : INPUT_KEYS) {
            if (CATALYST_KEYS.contains(key) || !json.has(key)) continue;
            readInputs(json.get(key), parsed);
        }
        return parsed.slots.isEmpty() ? null : parsed;
    }

    private static boolean readOutput(JsonElement element, Parsed parsed) {
        if (element == null || element.isJsonNull()) return false;
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (readOutput(child, parsed)) return true;
            }
            return false;
        }
        if (element.isJsonPrimitive()) {
            String id = element.getAsString();
            if (id.startsWith("#") || id.indexOf(':') < 0) return false;
            parsed.output = id.toLowerCase(Locale.ROOT);
            return true;
        }
        if (!element.isJsonObject()) return false;
        JsonObject object = element.getAsJsonObject();
        if (object.has("fluid")) return false;
        if (object.has("chance") && number(object.get("chance"), 1) < 1) return false;
        String id = string(object, "item", "id");
        if (id == null && object.has("item") && object.get("item").isJsonObject()) {
            return readOutput(object.get("item"), parsed);
        }
        if (id == null || id.startsWith("#")) return false;
        parsed.output = id.toLowerCase(Locale.ROOT);
        parsed.outputCount = count(object);
        return true;
    }

    private static void readShaped(JsonObject json, Parsed parsed) {
        JsonObject keys = json.getAsJsonObject("key");
        for (JsonElement row : json.getAsJsonArray("pattern")) {
            String line = row.getAsString();
            for (int i = 0; i < line.length(); i++) {
                String symbol = String.valueOf(line.charAt(i));
                if (symbol.equals(" ") || !keys.has(symbol)) continue;
                List<Ref> slot = alternatives(keys.get(symbol));
                if (!slot.isEmpty()) parsed.slots.add(slot);
            }
        }
    }

    private static void readInputs(JsonElement element, Parsed parsed) {
        if (element == null || element.isJsonNull()) return;
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                List<Ref> slot = alternatives(child);
                if (!slot.isEmpty()) parsed.slots.add(slot);
            }
            return;
        }
        if (element.isJsonObject() && !looksLikeIngredient(element.getAsJsonObject())) {
            // Named slots, e.g. {"barrel": {...}, "grip": {...}}
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (CATALYST_KEYS.contains(entry.getKey().toLowerCase(Locale.ROOT))) continue;
                List<Ref> slot = alternatives(entry.getValue());
                if (!slot.isEmpty()) parsed.slots.add(slot);
            }
            return;
        }
        List<Ref> slot = alternatives(element);
        if (!slot.isEmpty()) parsed.slots.add(slot);
    }

    private static boolean looksLikeIngredient(JsonObject object) {
        return object.has("item") || object.has("tag") || object.has("id") || object.has("items")
                || object.has("ingredient") || object.has("fluid") || object.has("type");
    }

    private static List<Ref> alternatives(JsonElement element) {
        List<Ref> result = new ArrayList<Ref>();
        collect(element, 1, result);
        return result;
    }

    private static void collect(JsonElement element, double outerCount, List<Ref> result) {
        if (element == null || element.isJsonNull()) return;
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement child : array) collect(child, outerCount, result);
            return;
        }
        if (element.isJsonPrimitive()) {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (!primitive.isString()) return;
            String value = primitive.getAsString();
            if (value.startsWith("#")) result.add(new Ref(true, value.substring(1), outerCount));
            else if (value.indexOf(':') > 0) result.add(new Ref(false, value, outerCount));
            return;
        }
        if (!element.isJsonObject()) return;
        JsonObject object = element.getAsJsonObject();
        if (object.has("fluid") || object.has("fluidTag") || object.has("fluid_tag")) return;
        double count = outerCount * count(object);
        if (object.has("ingredient")) {
            collect(object.get("ingredient"), count, result);
            return;
        }
        if (object.has("items") && !object.get("items").isJsonPrimitive()) {
            collect(object.get("items"), count, result);
            return;
        }
        String tag = string(object, "tag");
        if (tag != null) {
            result.add(new Ref(true, tag.startsWith("#") ? tag.substring(1) : tag, count));
            return;
        }
        String id = string(object, "item", "id", "items");
        if (id != null) {
            if (id.startsWith("#")) result.add(new Ref(true, id.substring(1), count));
            else result.add(new Ref(false, id, count));
        }
    }

    private static double count(JsonObject object) {
        for (String key : new String[]{"count", "amount", "Count", "quantity"}) {
            if (object.has(key)) return Math.max(1, Math.min(4096, number(object.get(key), 1)));
        }
        return 1;
    }

    private static double number(JsonElement element, double fallback) {
        try {
            return element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber() ? element.getAsDouble() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static String string(JsonObject object, String... keys) {
        for (String key : keys) {
            JsonElement value = object.get(key);
            if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                return value.getAsString();
            }
        }
        return null;
    }
}
