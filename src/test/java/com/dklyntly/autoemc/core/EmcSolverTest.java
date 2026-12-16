package com.dklyntly.autoemc.core;

import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class EmcSolverTest {

    private static final EmcSolver.Policy ANY = key -> true;

    private static CoreRecipe recipe(String id, String output, double count, String... inputs) {
        CoreRecipe recipe = new CoreRecipe(id, "test", output, count);
        for (String input : inputs) {
            String[] parts = input.split("\\*");
            if (parts.length == 2) recipe.addSlot().option(parts[1], Double.parseDouble(parts[0]));
            else recipe.addSlot().option(input, 1);
        }
        return recipe;
    }

    private static Map<String, Long> anchors(Object... pairs) {
        Map<String, Long> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], ((Number) pairs[i + 1]).longValue());
        return map;
    }

    private static EmcSolver.Result solve(Map<String, Long> anchors, Map<String, EmcSolver.Seed> seeds, CoreRecipe... recipes) {
        return EmcSolver.solve(anchors, seeds, Arrays.asList(recipes), ANY, 1e12);
    }

    private static long value(EmcSolver.Result result, String key) {
        EmcSolver.Value value = result.values.get(key);
        return value == null ? -1 : value.whole();
    }

    @Test
    void compressionLoopDoesNotInflate() {
        EmcSolver.Result result = solve(anchors("mod:ingot", 256), Map.of(),
                recipe("block", "mod:block", 1, "9*mod:ingot"),
                recipe("unblock", "mod:ingot", 9, "mod:block"));
        assertEquals(2304, value(result, "mod:block"));
        assertFalse(result.values.containsKey("mod:ingot"), "anchors are never rewritten");
    }

    @Test
    void cyclicRecipeWithToolDoesNotCreateCobblestoneAt16385() {
        // GitHub #5: a non-consumed tool plus cobblestone makes cobblestone, and gravel back to cobblestone.
        CoreRecipe crush = recipe("crush", "mod:gravel_dust", 1, "minecraft:cobblestone");
        CoreRecipe toolSlot = crush;
        CoreRecipe.Slot tool = toolSlot.addSlot();
        tool.option("mod:hammer", 1);
        tool.catalyst = true;
        CoreRecipe back = recipe("back", "mod:packed", 1, "mod:gravel_dust", "mod:hammer");
        back.slots.get(1).catalyst = true;
        EmcSolver.Result result = solve(anchors("minecraft:cobblestone", 1, "mod:hammer", 16384), Map.of(), crush, back);
        assertEquals(1, value(result, "mod:gravel_dust"));
        assertEquals(1, value(result, "mod:packed"));
    }

    @Test
    void reusableAmuletIsNotCharged() {
        // GitHub #2: Evertide Amulet + dirt -> grass must not include the amulet.
        CoreRecipe grass = recipe("grass", "mod:grass", 1, "mod:dirt");
        CoreRecipe.Slot amulet = grass.addSlot();
        amulet.option("projecte:evertide_amulet", 1);
        amulet.catalyst = true;
        EmcSolver.Result result = solve(anchors("mod:dirt", 1, "projecte:evertide_amulet", 400000), Map.of(), grass);
        assertEquals(1, value(result, "mod:grass"));
    }

    @Test
    void remainderIsRefunded() {
        CoreRecipe cake = new CoreRecipe("cake", "test", "mod:cake", 1);
        cake.addSlot().option("mod:milk_bucket", 1, "mod:bucket", 1);
        cake.addSlot().option("mod:sugar", 1);
        EmcSolver.Result result = solve(anchors("mod:milk_bucket", 832, "mod:bucket", 768, "mod:sugar", 32), Map.of(), cake);
        assertEquals(96, value(result, "mod:cake"));
    }

    @Test
    void cheapestOptionAndCheapestRecipeWin() {
        CoreRecipe a = new CoreRecipe("a", "test", "mod:thing", 1);
        a.addSlot().option("mod:gold", 1).option("mod:iron", 1);
        CoreRecipe b = recipe("b", "mod:thing", 1, "mod:diamond");
        EmcSolver.Result result = solve(anchors("mod:gold", 2048, "mod:iron", 256, "mod:diamond", 8192), Map.of(), a, b);
        assertEquals(256, value(result, "mod:thing"));
        assertEquals("a", result.values.get("mod:thing").via);
    }

    @Test
    void duplicationLoopCannotDriveValuesDown() {
        EmcSolver.Result result = solve(anchors("mod:seed", 16), Map.of(),
                recipe("split", "mod:half", 2, "mod:seed"),
                recipe("dupe", "mod:seed", 4, "mod:half"),
                recipe("dupe2", "mod:half", 8, "mod:half"));
        assertEquals(8, value(result, "mod:half"));
    }

    @Test
    void exactChainsBeatEstimates() {
        Map<String, EmcSolver.Seed> seeds = new HashMap<>();
        seeds.put("mod:machine", new EmcSolver.Seed(4, 32, "rarity guess", false));
        seeds.put("mod:ore", new EmcSolver.Seed(1, 1024, "tag c:ores/osmium", false));
        EmcSolver.Result result = solve(anchors("minecraft:iron_ingot", 256), seeds,
                recipe("ingot", "mod:ingot", 1, "mod:ore"),
                recipe("machine", "mod:machine", 1, "8*minecraft:iron_ingot", "mod:ingot"));
        assertEquals(1024, value(result, "mod:ingot"));
        assertEquals(256 * 8 + 1024, value(result, "mod:machine"), "built from parts, not from a guess about itself");
        assertEquals(1, result.values.get("mod:machine").tier);
    }

    @Test
    void exactRecipeBeatsCheaperEstimate() {
        Map<String, EmcSolver.Seed> seeds = new HashMap<>();
        seeds.put("mod:gear", new EmcSolver.Seed(3, 8, "guess", false));
        EmcSolver.Result result = solve(anchors("minecraft:iron_ingot", 256), seeds,
                recipe("gear", "mod:gear", 1, "4*minecraft:iron_ingot"));
        assertEquals(1024, value(result, "mod:gear"));
        assertEquals(0, result.values.get("mod:gear").tier);
    }

    @Test
    void sourcelessCycleFallsBackToEstimatesWithoutBlowingUp() {
        Map<String, EmcSolver.Seed> seeds = new HashMap<>();
        seeds.put("mod:raw", new EmcSolver.Seed(3, 1024, "tag", false));
        seeds.put("mod:raw_block", new EmcSolver.Seed(3, 9216, "tag", false));
        EmcSolver.Result result = solve(anchors(), seeds,
                recipe("pack", "mod:raw_block", 1, "9*mod:raw"),
                recipe("unpack", "mod:raw", 9, "mod:raw_block"),
                recipe("smelt", "mod:ingot", 1, "mod:raw"));
        assertEquals(1024, value(result, "mod:raw"));
        assertEquals(9216, value(result, "mod:raw_block"));
        assertEquals(1024, value(result, "mod:ingot"));
    }

    @Test
    void capLeavesItemUnpriced() {
        EmcSolver.Result result = EmcSolver.solve(anchors("mod:star", 139264), Map.of(),
                List.of(recipe("big", "mod:huge", 1, "100000000*mod:star")), ANY, 1e12);
        assertFalse(result.values.containsKey("mod:huge"));
        assertTrue(result.overCap.containsKey("mod:huge"));
    }

    @Test
    void zeroAnchorBlocksAndPolicyProtects() {
        EmcSolver.Result result = EmcSolver.solve(anchors("mod:creative", 0, "mod:dirt", 1), Map.of(),
                List.of(recipe("a", "mod:x", 1, "mod:creative"), recipe("b", "minecraft:diamond", 1, "mod:dirt"),
                        recipe("c", "mod:creative", 1, "mod:dirt")),
                key -> !key.startsWith("minecraft:"), 1e12);
        assertFalse(result.values.containsKey("mod:x"));
        assertFalse(result.values.containsKey("minecraft:diamond"));
        assertFalse(result.values.containsKey("mod:creative"));
    }

    @Test
    void fixedRecipeOverridesOtherRecipes() {
        CoreRecipe fixed = recipe("fixed", "mod:out", 1, "mod:a");
        fixed.fixed = true;
        EmcSolver.Result result = solve(anchors("mod:a", 100, "mod:b", 1), Map.of(), fixed, recipe("cheap", "mod:out", 1, "mod:b"));
        assertEquals(100, value(result, "mod:out"));
    }

    @Test
    void fractionsCarryThroughChains() {
        EmcSolver.Result result = solve(anchors("mod:a", 1), Map.of(),
                recipe("split", "mod:mb", 1000, "mod:a"),
                recipe("join", "mod:b", 1, "250*mod:mb"),
                recipe("join4", "mod:c", 1, "4*mod:b"));
        assertFalse(result.values.get("mod:mb").whole() > 0, "fractional values are not written");
        assertEquals(0, value(result, "mod:b"), "0.25 EMC is not a usable whole value");
        assertEquals(1, value(result, "mod:c"));
    }

    @Test
    void creditsRefundReturnedContainers() {
        CoreRecipe fill = recipe("fill", "mod:filled", 1, "mod:bucket", "mod:fluid");
        CoreRecipe empty = recipe("empty", "mod:fluid_out", 1, "mod:filled");
        empty.addCredit("mod:bucket", 1);
        EmcSolver.Result result = solve(anchors("mod:bucket", 768, "mod:fluid", 10), Map.of(), fill, empty);
        assertEquals(778, value(result, "mod:filled"));
        assertEquals(10, value(result, "mod:fluid_out"));
    }

    @Test
    void largePackSolvesQuickly() {
        List<CoreRecipe> recipes = new ArrayList<>();
        Map<String, Long> anchors = new HashMap<>();
        for (int i = 0; i < 2000; i++) anchors.put("base:" + i, (long) (1 + i % 50));
        Random random = new Random(7);
        for (int i = 0; i < 150000; i++) {
            CoreRecipe r = new CoreRecipe("r" + i, "test", "mod:" + random.nextInt(60000), 1 + random.nextInt(4));
            for (int s = 0; s < 1 + random.nextInt(9); s++) {
                CoreRecipe.Slot slot = r.addSlot();
                for (int o = 0; o < 1 + random.nextInt(6); o++) {
                    slot.option(random.nextBoolean() ? "base:" + random.nextInt(2000) : "mod:" + random.nextInt(60000), 1);
                }
            }
            recipes.add(r);
        }
        EmcSolver.Result result = EmcSolver.solve(anchors, Map.of(), recipes, ANY, 1e12);
        assertTrue(result.elapsedMillis < 10000, "took " + result.elapsedMillis + "ms");
        assertTrue(result.values.size() > 1000);
    }
}
