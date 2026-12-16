package com.dklyntly.autoemc.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loader-independent description of one way to make an item.
 *
 * <p>Every slot is one ingredient position. A slot is paid for with the
 * cheapest of its options. A catalyst slot (tool left in the grid, mold,
 * amulet, blueprint, ...) costs nothing, because it is not consumed.</p>
 *
 * <p>This class is shared, byte for byte, by the 1.16.5, 1.20.1 and 1.21.1
 * builds. Keep it Java 8 compatible.</p>
 */
public final class CoreRecipe {

    public final String id;
    public final String type;
    public final String output;
    public final double outputCount;
    public final List<Slot> slots = new ArrayList<Slot>();
    /** Items handed back by the recipe (buckets, returned containers). Their value is refunded. */
    public final Map<String, Double> credits = new LinkedHashMap<String, Double>();
    /**
     * A fixed recipe defines its output's value on its own: when an output has
     * at least one fixed recipe, its ordinary recipes are ignored. This mirrors
     * ProjectE's setValueFromConversion.
     */
    public boolean fixed;

    public CoreRecipe(String id, String type, String output, double outputCount) {
        this.id = id;
        this.type = type == null ? "" : type;
        this.output = output;
        this.outputCount = outputCount <= 0 ? 1 : outputCount;
    }

    public Slot addSlot() {
        Slot slot = new Slot();
        slots.add(slot);
        return slot;
    }

    public CoreRecipe addCredit(String key, double amount) {
        if (key != null && amount > 0) {
            Double previous = credits.get(key);
            credits.put(key, previous == null ? amount : previous + amount);
        }
        return this;
    }

    /** True when at least one slot is actually consumed. */
    public boolean consumesSomething() {
        for (Slot slot : slots) {
            if (!slot.catalyst && !slot.options.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder();
        builder.append(id).append(" -> ").append(outputCount == 1 ? "" : fmt(outputCount) + "x ").append(output).append(" from ");
        for (int i = 0; i < slots.size(); i++) {
            if (i > 0) builder.append(" + ");
            builder.append(slots.get(i));
        }
        if (!credits.isEmpty()) builder.append(" returning ").append(credits);
        return builder.toString();
    }

    static String fmt(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    public static final class Slot {
        public final List<Option> options = new ArrayList<Option>();
        /** Not consumed: costs nothing and needs no value. */
        public boolean catalyst;

        public Slot option(String key, double amount) {
            return option(key, amount, null, 0);
        }

        public Slot option(String key, double amount, String remainder, double remainderAmount) {
            if (key == null) return this;
            for (Option existing : options) {
                if (existing.key.equals(key)) return this;
            }
            options.add(new Option(key, amount <= 0 ? 1 : amount, remainder, remainderAmount));
            return this;
        }

        @Override
        public String toString() {
            StringBuilder builder = new StringBuilder(catalyst ? "catalyst[" : "[");
            int shown = 0;
            for (Option option : options) {
                if (shown > 0) builder.append(" | ");
                if (++shown > 4) {
                    builder.append("... ").append(options.size() - 4).append(" more");
                    break;
                }
                builder.append(option);
            }
            return builder.append(']').toString();
        }
    }

    public static final class Option {
        public final String key;
        public final double amount;
        /** Item left behind when this option is used (bucket from milk bucket). May be null. */
        public final String remainder;
        public final double remainderAmount;

        Option(String key, double amount, String remainder, double remainderAmount) {
            this.key = key;
            this.amount = amount;
            this.remainder = remainder;
            this.remainderAmount = remainder == null ? 0 : (remainderAmount <= 0 ? 1 : remainderAmount);
        }

        @Override
        public String toString() {
            return (amount == 1 ? "" : fmt(amount) + "x ") + key + (remainder == null ? "" : " (returns " + remainder + ")");
        }
    }
}
