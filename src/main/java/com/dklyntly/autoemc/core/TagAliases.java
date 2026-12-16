package com.dklyntly.autoemc.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Translates between Forge-era {@code forge:} item tags and the common
 * {@code c:} tags that NeoForge 1.21 uses, so configs written for one version
 * keep working on another (CurseForge report: the 1.21 config still used
 * {@code #forge:} tags and matched nothing).
 */
public final class TagAliases {

    private static final Map<String, String> FORGE_TO_C = new HashMap<String, String>();

    static {
        String[][] renamed = {
                {"stone", "stones"}, {"cobblestone", "cobblestones"}, {"sand", "sands"}, {"sandstone", "sandstone/blocks"},
                {"gravel", "gravels"}, {"netherrack", "netherracks"}, {"obsidian", "obsidians"}, {"end_stones", "end_stones"},
                {"glass", "glass_blocks"}, {"glass_panes", "glass_panes"}, {"chests", "chests"}, {"barrels", "barrels"},
                {"string", "strings"}, {"slimeballs", "slime_balls"}, {"feathers", "feathers"}, {"leather", "leathers"},
                {"bones", "bones"}, {"gunpowder", "gunpowders"}, {"eggs", "eggs"}, {"mushrooms", "mushrooms"},
                {"rods/blaze", "rods/blaze"}, {"rods/wooden", "rods/wooden"}, {"heads", "heads"}, {"ender_pearls", "ender_pearls"},
                {"crops", "crops"}, {"seeds", "seeds"}, {"dyes", "dyes"}, {"fences", "fences"}, {"fence_gates", "fence_gates"},
                {"nether_stars", "nether_stars"}, {"bookshelves", "bookshelves"}, {"buckets/water", "buckets/water"},
        };
        for (String[] pair : renamed) FORGE_TO_C.put(pair[0], pair[1]);
    }

    private TagAliases() {
    }

    /** One spelling for both loaders, used for comparisons: {@code forge:ingots/iron} becomes {@code c:ingots/iron}. */
    public static String canonical(String tag) {
        String value = tag.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("#")) value = value.substring(1);
        if (value.startsWith("forge:")) {
            String path = value.substring("forge:".length());
            String renamed = FORGE_TO_C.get(path);
            return "c:" + (renamed == null ? path : renamed);
        }
        return value;
    }

    /**
     * Tags to try, best first. On 1.21 the {@code c:} spelling comes first, on
     * Forge the {@code forge:} spelling does; the other one is kept as a
     * fallback because many mods publish both.
     */
    public static List<String> candidates(String tag, boolean preferCommon) {
        String value = tag.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("#")) value = value.substring(1);
        List<String> result = new ArrayList<String>();
        String common = canonical(value);
        String forge = null;
        if (common.startsWith("c:")) {
            String path = common.substring(2);
            forge = "forge:" + path;
            for (Map.Entry<String, String> entry : FORGE_TO_C.entrySet()) {
                if (entry.getValue().equals(path)) {
                    forge = "forge:" + entry.getKey();
                    break;
                }
            }
        }
        if (preferCommon) {
            add(result, common);
            add(result, value);
            add(result, forge);
        } else {
            add(result, forge);
            add(result, value);
            add(result, common);
        }
        return result;
    }

    private static void add(List<String> list, String value) {
        if (value != null && !list.contains(value)) list.add(value);
    }
}
