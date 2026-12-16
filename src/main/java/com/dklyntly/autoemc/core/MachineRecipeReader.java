package com.dklyntly.autoemc.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads a machine recipe's encoded JSON into consumed inputs and its main output, keeping item, fluid and
 * chemical stacks apart. It has no Minecraft dependency so every mod shape can be unit tested from real JSON.
 *
 * <p>Shapes handled: vanilla and NeoForge ingredients ({@code item}, {@code tag}, arrays, {@code neoforge:compound}
 * {@code children}), sized ingredients ({@code ingredient} + {@code count}/{@code amount}), item stacks
 * ({@code id}/{@code item} + {@code count}), fluid stacks and sized fluid ingredients ({@code fluid}, {@code id} or
 * {@code tag} + {@code amount}), Mekanism chemical stacks, Modern Industrialization style {@code amount} and
 * {@code probability}, block states ({@code Name}/{@code block}) and chance outputs ({@code chance},
 * {@code probability}). Anything with a chance below one is never taken as the main output.</p>
 */
public final class MachineRecipeReader {
    public enum Kind { ITEM, ITEM_TAG, FLUID, FLUID_TAG, CHEMICAL, CHEMICAL_TAG }

    public static final class Stack {
        public final Kind kind;
        public final String id;
        public final long amount;
        public final double chance;
        /** True when the stack names data components, so it is a specific variant of its item. */
        public boolean components;
        /** The raw component map when {@link #components} is set. */
        public JsonObject componentsJson;

        public Stack(Kind kind, String id, long amount, double chance) {
            this.kind = kind;
            this.id = id;
            this.amount = amount;
            this.chance = chance;
        }

        public boolean fluid() { return kind == Kind.FLUID || kind == Kind.FLUID_TAG; }
        public boolean chemical() { return kind == Kind.CHEMICAL || kind == Kind.CHEMICAL_TAG; }
        public boolean tag() { return kind == Kind.ITEM_TAG || kind == Kind.FLUID_TAG || kind == Kind.CHEMICAL_TAG; }

        @Override public String toString() { return kind + ":" + id + "x" + amount + (chance < 1 ? "@" + chance : ""); }
    }

    /** One consumed input; alternatives are interchangeable. */
    public static final class Slot {
        public final List<Stack> alternatives = new ArrayList<Stack>();
        @Override public String toString() { return alternatives.toString(); }
    }

    public static final class Parsed {
        public final List<Slot> inputs = new ArrayList<Slot>();
        public final List<Stack> outputs = new ArrayList<Stack>();

        /** First guaranteed item or fluid output, or null. */
        public Stack mainOutput() {
            for (Stack stack : outputs) {
                if (stack.chance >= 1 && stack.amount > 0 && !stack.chemical()) return stack;
            }
            return null;
        }

        public boolean usesChemicals() {
            for (Slot slot : inputs) for (Stack stack : slot.alternatives) if (stack.chemical()) return true;
            Stack main = mainOutput();
            return main != null && main.chemical();
        }
    }

    /** Key layout of one recipe family. Keys are top-level JSON keys, or dotted paths such as {@code input.ingredient}. */
    public static final class Layout {
        public final List<String> inputKeys = new ArrayList<String>();
        public final List<String> outputKeys = new ArrayList<String>();
        /** Inputs that are present but never consumed, e.g. molds and presses. */
        public final List<String> catalystKeys = new ArrayList<String>();
        /** Catalyst keys that are consumed when a boolean field is true, e.g. cast when consume_cast. */
        public final java.util.Map<String, String> consumedIf = new java.util.HashMap<String, String>();

        public Layout consumedWhen(String key, String flag) {
            consumedIf.put(key, flag);
            return this;
        }

        public static Layout of(String inputs, String outputs) {
            Layout layout = new Layout();
            for (String key : split(inputs)) layout.inputKeys.add(key);
            for (String key : split(outputs)) layout.outputKeys.add(key);
            return layout;
        }

        public Layout catalysts(String keys) {
            for (String key : split(keys)) catalystKeys.add(key);
            return this;
        }

        private static String[] split(String text) {
            return text == null || text.trim().isEmpty() ? new String[0] : text.trim().split("\\s*,\\s*");
        }
    }

    /** Default layout covering most machine mods; used when a spec gives none. */
    public static final Layout DEFAULT = Layout.of(
            "ingredients,ingredient,inputs,input,item_inputs,fluid_inputs,fluid_input,fluidInput,fluid_ingredient,"
                    + "fluidIngredient,fluid_ingredients,fluidIngredients,inputFluid,input_fluid,itemInput,item_input,"
                    + "mainInput,main_input,extraInput,extra_input,secondaryInput,chemicalInput,chemical_input,"
                    + "base,addition,additions,material,materials,reagent,reagents,items",
            "result,results,output,outputs,item_outputs,fluid_outputs,fluid_output,fluidOutput,outputFluid,"
                    + "output_fluid,fluidResult,fluid_result,itemOutput,item_output,product,products,main_output")
            .catalysts("mold,mould,blueprint,tool,catalyst,die,press,cast,template_reusable,activator,reusable");

    private MachineRecipeReader() {}

    public static Parsed read(JsonObject json, Layout layout) {
        if (json == null) return null;
        if (layout == null) layout = DEFAULT;
        Parsed parsed = new Parsed();
        for (String key : layout.outputKeys) {
            JsonElement element = path(json, key);
            if (element != null) readOutputs(element, hint(key), parsed.outputs);
        }
        if (json.has("pattern") && json.has("key") && json.get("key").isJsonObject()) {
            readPattern(json, parsed);
        }
        for (String key : layout.inputKeys) {
            if (layout.catalystKeys.contains(key)) continue;
            JsonElement element = path(json, key);
            if (element != null) readInputs(element, hint(key), listKey(key), layout, parsed.inputs);
        }
        for (java.util.Map.Entry<String, String> entry : layout.consumedIf.entrySet()) {
            JsonElement flag = path(json, entry.getValue());
            JsonElement element = path(json, entry.getKey());
            if (element != null && flag != null && flag.isJsonPrimitive() && flag.getAsBoolean()) {
                readInputs(element, hint(entry.getKey()), false, layout, parsed.inputs);
            }
        }
        return parsed;
    }

    static JsonElement path(JsonObject json, String key) {
        JsonElement current = json;
        for (String part : key.split("\\.")) {
            if (current == null || !current.isJsonObject() || !current.getAsJsonObject().has(part)) return null;
            current = current.getAsJsonObject().get(part);
        }
        return current == null || current.isJsonNull() ? null : current;
    }

    private static Kind hint(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.contains("fluid")) return Kind.FLUID;
        if (lower.contains("chemical") || lower.contains("gas") || lower.contains("slurry") || lower.contains("infus")
                || lower.contains("pigment")) return Kind.CHEMICAL;
        return Kind.ITEM;
    }

    private static void readPattern(JsonObject json, Parsed parsed) {
        JsonObject keys = json.getAsJsonObject("key");
        for (JsonElement row : json.getAsJsonArray("pattern")) {
            String line = row.getAsString();
            for (int i = 0; i < line.length(); i++) {
                String symbol = String.valueOf(line.charAt(i));
                if (symbol.equals(" ") || !keys.has(symbol)) continue;
                Slot slot = slot(keys.get(symbol), Kind.ITEM);
                if (!slot.alternatives.isEmpty()) parsed.inputs.add(slot);
            }
        }
    }

    /** Plural keys hold one slot per entry; singular keys hold one ingredient whose array entries are alternatives. */
    static boolean listKey(String key) {
        String last = key.substring(key.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        return last.endsWith("s") && !last.equals("mass") && !last.endsWith("ss");
    }

    private static void readInputs(JsonElement element, Kind hint, boolean list, Layout layout, List<Slot> into) {
        if (element.isJsonArray() && !list) {
            Slot slot = slot(element, hint);
            if (!slot.alternatives.isEmpty()) into.add(slot);
            return;
        }
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                Slot slot = slot(child, hint);
                if (!slot.alternatives.isEmpty()) into.add(slot);
            }
            return;
        }
        if (element.isJsonObject() && !looksLikeStack(element.getAsJsonObject())) {
            for (java.util.Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                if (layout.catalystKeys.contains(entry.getKey())) continue;
                Kind childHint = entry.getKey().toLowerCase(Locale.ROOT).contains("fluid") ? Kind.FLUID : hint;
                readInputs(entry.getValue(), childHint, listKey(entry.getKey()), layout, into);
            }
            return;
        }
        Slot slot = slot(element, hint);
        if (!slot.alternatives.isEmpty()) into.add(slot);
    }

    private static void readOutputs(JsonElement element, Kind hint, List<Stack> into) {
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) readOutputs(child, hint, into);
            return;
        }
        if (element.isJsonObject() && !looksLikeStack(element.getAsJsonObject())) {
            for (java.util.Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                Kind childHint = entry.getKey().toLowerCase(Locale.ROOT).contains("fluid") ? Kind.FLUID : hint;
                readOutputs(entry.getValue(), childHint, into);
            }
            return;
        }
        Slot slot = slot(element, hint);
        if (!slot.alternatives.isEmpty()) into.add(slot.alternatives.get(0));
    }

    static boolean looksLikeStack(JsonObject object) {
        for (String key : new String[]{"item", "tag", "id", "fluid", "fluid_tag", "fluidTag", "chemical", "gas",
                "ingredient", "children", "Name", "block", "items", "type", "stack", "basePredicate", "values", "result"}) {
            if (object.has(key)) return true;
        }
        return false;
    }

    /** Parses one ingredient-like value into its alternatives. */
    static Slot slot(JsonElement element, Kind hint) {
        Slot slot = new Slot();
        collect(element, hint, 1, 1, false, slot.alternatives);
        return slot;
    }

    private static void collect(JsonElement element, Kind hint, long multiplier, double chance, boolean sized, List<Stack> into) {
        if (element == null || element.isJsonNull()) return;
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) collect(child, hint, multiplier, chance, sized, into);
            return;
        }
        if (element.isJsonPrimitive()) {
            if (!element.getAsJsonPrimitive().isString()) return;
            String text = element.getAsString().toLowerCase(Locale.ROOT);
            if (text.startsWith("#")) add(into, tagKind(hint), text.substring(1), multiplier, chance, sized);
            else if (text.indexOf(':') > 0) add(into, plainKind(hint), text, multiplier, chance, sized);
            return;
        }
        JsonObject object = element.getAsJsonObject();
        int before = into.size();
        collectObject(object, hint, multiplier, chance, sized, into);
        if (object.has("components") && !object.get("components").isJsonNull()
                && !(object.get("components").isJsonObject() && object.getAsJsonObject("components").size() == 0)) {
            JsonObject map = object.get("components").isJsonObject() ? object.getAsJsonObject("components") : null;
            for (int i = before; i < into.size(); i++) {
                into.get(i).components = true;
                into.get(i).componentsJson = map;
            }
        }
    }

    private static void collectObject(JsonObject object, Kind hint, long multiplier, double chance, boolean sized, List<Stack> into) {
        long explicit = amountOf(object);
        long amount = multiplier * Math.max(1, explicit);
        boolean seen = sized || explicit > 0;
        if (explicit == 0 && hasAmountKey(object)) return;
        double ownChance = chance * chanceOf(object);
        String type = string(object, "type");

        if (object.has("children") && object.get("children").isJsonArray()) {
            collect(object.get("children"), hint, amount, ownChance, seen, into);
            return;
        }
        if ("neoforge:difference".equals(type) || "neoforge:intersection".equals(type)) {
            collect(object.has("base") ? object.get("base") : object.get("children"), hint, amount, ownChance, seen, into);
            return;
        }
        if (object.has("ingredient")) {
            Kind inner = hint;
            collect(object.get("ingredient"), inner, amount, ownChance, seen, into);
            return;
        }
        if (object.has("result") && object.get("result").isJsonObject() && !object.has("id") && !object.has("item")) {
            // Output wrappers such as {"chance": 0.5, "result": {...}}.
            collect(object.get("result"), hint, amount, ownChance, seen, into);
            return;
        }
        if (object.has("stack") && object.get("stack").isJsonObject()) {
            collect(object.get("stack"), hint, amount, ownChance, seen, into);
            return;
        }
        if (object.has("basePredicate")) {
            collect(object.get("basePredicate"), hint, amount, ownChance, seen, into);
            return;
        }
        if (object.has("chemical") || object.has("gas")) {
            String id = string(object, "chemical", "gas");
            if (id != null) add(into, Kind.CHEMICAL, id, amount, ownChance, seen);
            else collect(object.has("chemical") ? object.get("chemical") : object.get("gas"), Kind.CHEMICAL, amount, ownChance, seen, into);
            return;
        }
        if (object.has("fluid_tag") || object.has("fluidTag")) {
            add(into, Kind.FLUID_TAG, string(object, "fluid_tag", "fluidTag"), amount, ownChance, seen);
            return;
        }
        if (object.has("fluid")) {
            JsonElement fluid = object.get("fluid");
            if (fluid.isJsonPrimitive()) {
                String id = fluid.getAsString();
                if (id.startsWith("#")) add(into, Kind.FLUID_TAG, id.substring(1), amount, ownChance, seen);
                else add(into, Kind.FLUID, id, amount, ownChance, seen);
            } else {
                collect(fluid, Kind.FLUID, amount, ownChance, seen, into);
            }
            return;
        }
        if (object.has("tag") && !object.get("tag").isJsonPrimitive()) {
            collect(object.get("tag"), hint, amount, ownChance, seen, into);
            return;
        }
        if (object.has("tag")) {
            String tag = string(object, "tag");
            if (tag != null) add(into, tagKind(hint), tag.startsWith("#") ? tag.substring(1) : tag, amount, ownChance, seen);
            return;
        }
        if (object.has("item")) {
            JsonElement item = object.get("item");
            if (item.isJsonPrimitive()) add(into, hint == Kind.FLUID ? Kind.FLUID : Kind.ITEM, item.getAsString(), amount, ownChance, seen);
            else collect(item, Kind.ITEM, amount, ownChance, seen, into);
            return;
        }
        if (object.has("values")) {
            collect(object.get("values"), hint, amount, ownChance, seen, into);
            return;
        }
        if (object.has("items")) {
            collect(object.get("items"), hint, amount, ownChance, seen, into);
            return;
        }
        if (object.has("id") && object.get("id").isJsonPrimitive()) {
            // 1.21 item stacks carry "count"; fluid stacks carry "amount".
            Kind kind = hint == Kind.ITEM && object.has("amount") && !object.has("count") ? Kind.FLUID : plainKind(hint);
            add(into, kind, object.get("id").getAsString(), amount, ownChance, seen);
            return;
        }
        if (object.has("Name") && object.get("Name").isJsonPrimitive()) {
            add(into, Kind.ITEM, object.get("Name").getAsString(), amount, ownChance, seen);
            return;
        }
        if (object.has("block") && object.get("block").isJsonPrimitive()) {
            add(into, Kind.ITEM, object.get("block").getAsString(), amount, ownChance, seen);
        }
    }

    private static void add(List<Stack> into, Kind kind, String id, long amount, double chance, boolean seen) {
        // A fluid with no amount anywhere around it is a bucket.
        if (!seen && (kind == Kind.FLUID || kind == Kind.FLUID_TAG)) amount *= 1000;
        if (id == null || id.isEmpty() || id.indexOf(':') < 0 || amount <= 0) return;
        into.add(new Stack(kind, id.toLowerCase(Locale.ROOT), amount, chance));
    }

    private static Kind tagKind(Kind hint) {
        return hint == Kind.FLUID ? Kind.FLUID_TAG : hint == Kind.CHEMICAL ? Kind.CHEMICAL_TAG : Kind.ITEM_TAG;
    }

    private static Kind plainKind(Kind hint) {
        return hint == Kind.FLUID ? Kind.FLUID : hint == Kind.CHEMICAL ? Kind.CHEMICAL : Kind.ITEM;
    }

    private static final String[] AMOUNT_KEYS = {"count", "amount", "Count", "Amount", "size", "#"};

    /** The explicit amount, or 0 when none is given (or it is zero). */
    private static long amountOf(JsonObject object) {
        for (String key : AMOUNT_KEYS) {
            if (object.has(key) && object.get(key).isJsonPrimitive() && object.get(key).getAsJsonPrimitive().isNumber()) {
                double value = object.get(key).getAsDouble();
                return value <= 0 ? 0 : Math.max(1, Math.round(value));
            }
        }
        return 0;
    }

    private static boolean hasAmountKey(JsonObject object) {
        for (String key : AMOUNT_KEYS) {
            if (object.has(key) && object.get(key).isJsonPrimitive() && object.get(key).getAsJsonPrimitive().isNumber()) return true;
        }
        return false;
    }

    private static double chanceOf(JsonObject object) {
        for (String key : new String[]{"chance", "probability", "Chance"}) {
            if (object.has(key) && object.get(key).isJsonPrimitive() && object.get(key).getAsJsonPrimitive().isNumber()) {
                double value = Math.max(0, object.get(key).getAsDouble());
                // Some mods write percentages (25 = 25%).
                return value > 1 ? Math.min(1, value / 100.0) : value;
            }
        }
        return 1;
    }

    private static String string(JsonObject object, String... keys) {
        for (String key : keys) {
            if (object.has(key) && object.get(key).isJsonPrimitive()) return object.get(key).getAsString();
        }
        return null;
    }

    static JsonArray array(JsonElement element) {
        if (element == null) return new JsonArray();
        if (element.isJsonArray()) return element.getAsJsonArray();
        JsonArray array = new JsonArray();
        array.add(element);
        return array;
    }
}
