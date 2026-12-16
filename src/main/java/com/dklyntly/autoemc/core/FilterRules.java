package com.dklyntly.autoemc.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pack-author item and recipe filters (GitHub #4).
 *
 * <p>Entry syntax, case-insensitive:</p>
 * <ul>
 *   <li>{@code @modid} every item (or recipe) from that mod</li>
 *   <li>{@code #namespace:tag} every item in that item tag ({@code #forge:} and {@code #c:} are aliases)</li>
 *   <li>{@code modid:item_id} one item, {@code *} matches any text: {@code minecraft:*_spawn_egg}</li>
 *   <li>{@code type:modid:recipe_type} (recipe filters only) every recipe of that type</li>
 *   <li>any other text without a colon matches as a substring of the id (old AutoEMC behaviour)</li>
 * </ul>
 */
public final class FilterRules {

    /** Supplies the item tags of an item id, for {@code #tag} entries. */
    public interface TagLookup {
        Collection<String> tagsOf(String itemId);
    }

    private final List<String> mods = new ArrayList<String>();
    private final List<String> tags = new ArrayList<String>();
    private final List<Pattern> patterns = new ArrayList<Pattern>();
    private final List<String> fragments = new ArrayList<String>();
    private final List<Pattern> types = new ArrayList<Pattern>();

    private FilterRules() {
    }

    public static FilterRules parse(Collection<? extends String> entries) {
        FilterRules rules = new FilterRules();
        if (entries == null) return rules;
        for (String raw : entries) {
            if (raw == null) continue;
            String entry = raw.trim().toLowerCase(Locale.ROOT);
            if (entry.isEmpty() || entry.startsWith("//")) continue;
            if (entry.startsWith("@")) {
                rules.mods.add(entry.substring(1));
            } else if (entry.startsWith("#")) {
                rules.tags.add(TagAliases.canonical(entry.substring(1)));
            } else if (entry.startsWith("type:")) {
                rules.types.add(glob(entry.substring(5)));
            } else if (entry.indexOf(':') >= 0 || entry.indexOf('*') >= 0) {
                rules.patterns.add(glob(entry));
            } else {
                rules.fragments.add(entry);
            }
        }
        return rules;
    }

    public boolean isEmpty() {
        return mods.isEmpty() && tags.isEmpty() && patterns.isEmpty() && fragments.isEmpty() && types.isEmpty();
    }

    /** Matches an item id such as {@code mekanism:ingot_osmium} (component/NBT suffixes are ignored). */
    public boolean matchesItem(String key, TagLookup lookup) {
        if (key == null || isEmpty()) return false;
        String id = baseId(key);
        if (matchesId(id)) return true;
        if (!tags.isEmpty() && lookup != null) {
            Collection<String> itemTags = lookup.tagsOf(id);
            if (itemTags != null) {
                for (String tag : itemTags) {
                    if (tags.contains(TagAliases.canonical(tag))) return true;
                }
            }
        }
        return false;
    }

    /** Matches a recipe by id or by recipe type. */
    public boolean matchesRecipe(String recipeId, String recipeType) {
        if (isEmpty()) return false;
        if (recipeId != null && matchesId(recipeId.toLowerCase(Locale.ROOT))) return true;
        if (recipeType != null) {
            String type = recipeType.toLowerCase(Locale.ROOT);
            for (Pattern pattern : types) {
                if (pattern.matcher(type).matches()) return true;
            }
        }
        return false;
    }

    private boolean matchesId(String id) {
        int colon = id.indexOf(':');
        String namespace = colon < 0 ? "" : id.substring(0, colon);
        if (mods.contains(namespace)) return true;
        for (Pattern pattern : patterns) {
            if (pattern.matcher(id).matches()) return true;
        }
        for (String fragment : fragments) {
            if (id.contains(fragment)) return true;
        }
        return false;
    }

    /** Strips component/NBT data and lowercases: {@code minecraft:potion{...}} becomes {@code minecraft:potion}. */
    public static String baseId(String key) {
        String id = key.trim();
        if (id.startsWith("{")) {
            int at = id.indexOf("\"id\"");
            if (at >= 0) {
                int start = id.indexOf('"', id.indexOf(':', at + 4) + 1);
                int end = start < 0 ? -1 : id.indexOf('"', start + 1);
                if (start >= 0 && end > start) id = id.substring(start + 1, end);
            }
        }
        int brace = id.indexOf('{');
        if (brace > 0) id = id.substring(0, brace);
        int bracket = id.indexOf('[');
        if (bracket > 0) id = id.substring(0, bracket);
        return id.toLowerCase(Locale.ROOT);
    }

    static Pattern glob(String text) {
        StringBuilder regex = new StringBuilder();
        for (String part : text.split("\\*", -1)) {
            if (regex.length() > 0) regex.append(".*");
            regex.append(Pattern.quote(part));
        }
        return Pattern.compile(regex.toString());
    }

    public static List<String> none() {
        return Collections.emptyList();
    }
}
