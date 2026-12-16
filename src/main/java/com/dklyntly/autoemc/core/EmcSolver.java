package com.dklyntly.autoemc.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Cheapest-path EMC solver (AutoEMC 3).
 *
 * <p>Items are settled in order of increasing cost, the same way a shortest
 * path search settles nodes. Once an item is settled its value never changes,
 * so recipe loops (block to ingots to block, cobblestone made with a tool that
 * stays in the grid, duplication recipes) can neither inflate nor deflate a
 * value. Every value is the cheapest complete recipe chain that starts from
 * values ProjectE (or the pack) already knows.</p>
 *
 * <p>Values carry a confidence tier. Tier 0 is exact: anchored by ProjectE,
 * a manual value or a trusted baseline, and everything built only from tier 0
 * items. Higher tiers come from estimates (tag material values, rarity
 * guesses). A recipe result takes the worst tier of the inputs it uses, and
 * a lower tier always wins over a cheaper value from a higher tier. That way an
 * estimate is only used where no exact chain exists, and a crafted item is
 * priced from its estimated parts instead of from a guess about itself.</p>
 *
 * <p>Pure Java 8, no Minecraft classes. Shared by every AutoEMC version.</p>
 */
public final class EmcSolver {

    /** A starting value for an item that has no exact value yet. */
    public static final class Seed {
        public final int tier;
        public final double value;
        public final String reason;
        /** Fixed seeds behave like anchors: recipes never replace them. They are still reported as generated. */
        public final boolean fixed;

        public Seed(int tier, double value, String reason, boolean fixed) {
            this.tier = Math.max(0, tier);
            this.value = value;
            this.reason = reason;
            this.fixed = fixed;
        }
    }

    /** A settled value produced by the solver. */
    public static final class Value {
        public final int tier;
        public final double value;
        /** Recipe id or seed reason that produced the value. */
        public final String via;
        public final boolean fromRecipe;

        Value(int tier, double value, String via, boolean fromRecipe) {
            this.tier = tier;
            this.value = value;
            this.via = via;
            this.fromRecipe = fromRecipe;
        }

        /** Whole EMC as ProjectE stores it, or 0 when the value is below 1. */
        public long whole() {
            if (!(value >= 1)) return 0L;
            if (value >= 9.0E18) return Long.MAX_VALUE;
            return (long) Math.floor(value + 1e-9);
        }

        @Override
        public String toString() {
            return CoreRecipe.fmt(Math.floor(value * 1000) / 1000) + " (tier " + tier + ", via " + via + ")";
        }
    }

    /** Decides which items AutoEMC may give a value to. */
    public interface Policy {
        boolean mayAssign(String key);
    }

    public static final class Result {
        /** New values, keyed by item. Anchors are not repeated here. */
        public final Map<String, Value> values = new LinkedHashMap<String, Value>();
        /** Items whose cheapest chain exceeded the configured cap and were left unpriced. */
        public final Map<String, Double> overCap = new LinkedHashMap<String, Double>();
        public int recipesConsidered;
        public int recipesUnusable;
        public int settled;
        public long elapsedMillis;
    }

    private EmcSolver() {
    }

    public static Result solve(Map<String, Long> anchors, Map<String, Seed> seeds,
                               Collection<CoreRecipe> recipes, Policy policy, double maxValue) {
        return new Run(anchors, seeds, recipes, policy, maxValue).run();
    }

    // ------------------------------------------------------------------

    private static final int ROLE_OPTION = 0;
    private static final int ROLE_REMAINDER = 1;
    private static final int ROLE_CREDIT = 2;

    private static final class Watch {
        final RecipeState recipe;
        final int slot;
        final int option;
        final int role;
        final double amount;

        Watch(RecipeState recipe, int slot, int option, int role, double amount) {
            this.recipe = recipe;
            this.slot = slot;
            this.option = option;
            this.role = role;
            this.amount = amount;
        }
    }

    private static final class RecipeState {
        final CoreRecipe recipe;
        final double[] slotCost;
        final int[] slotTier;
        final boolean[] slotReady;
        int missingSlots;
        double credit;

        RecipeState(CoreRecipe recipe) {
            this.recipe = recipe;
            int n = recipe.slots.size();
            slotCost = new double[n];
            slotTier = new int[n];
            slotReady = new boolean[n];
        }
    }

    private static final class Candidate implements Comparable<Candidate> {
        final String key;
        final int tier;
        final double value;
        final String via;
        final boolean fromRecipe;

        Candidate(String key, int tier, double value, String via, boolean fromRecipe) {
            this.key = key;
            this.tier = tier;
            this.value = value;
            this.via = via;
            this.fromRecipe = fromRecipe;
        }

        @Override
        public int compareTo(Candidate other) {
            if (tier != other.tier) return tier < other.tier ? -1 : 1;
            int byValue = Double.compare(value, other.value);
            if (byValue != 0) return byValue;
            return key.compareTo(other.key);
        }

        boolean betterThan(Candidate other) {
            return other == null || compareTo(other) < 0;
        }
    }

    private static final class Run {
        private final Map<String, Long> anchors;
        private final Map<String, Seed> seeds;
        private final Collection<CoreRecipe> recipes;
        private final Policy policy;
        private final double maxValue;

        private final Map<String, List<Watch>> watchers = new HashMap<String, List<Watch>>();
        private final Map<String, Candidate> best = new HashMap<String, Candidate>();
        private final Map<String, Candidate> settled = new HashMap<String, Candidate>();
        private final Set<String> blocked = new HashSet<String>();
        private final Set<String> fixedOutputs = new HashSet<String>();
        private final PriorityQueue<Candidate> queue = new PriorityQueue<Candidate>();
        private final Result result = new Result();

        Run(Map<String, Long> anchors, Map<String, Seed> seeds, Collection<CoreRecipe> recipes,
            Policy policy, double maxValue) {
            this.anchors = anchors;
            this.seeds = seeds;
            this.recipes = recipes;
            this.policy = policy;
            this.maxValue = maxValue <= 0 ? Double.MAX_VALUE : maxValue;
        }

        Result run() {
            long started = System.currentTimeMillis();
            index();

            for (Map.Entry<String, Long> anchor : anchors.entrySet()) {
                Long value = anchor.getValue();
                if (value == null || value.longValue() <= 0L) {
                    // Explicit zero is a deliberate "no EMC" decision. It cannot pay for anything.
                    blocked.add(anchor.getKey());
                } else {
                    offer(new Candidate(anchor.getKey(), 0, value.doubleValue(), "known", false));
                }
            }
            for (Map.Entry<String, Seed> entry : seeds.entrySet()) {
                String key = entry.getKey();
                Seed seed = entry.getValue();
                if (anchors.containsKey(key) || seed == null || !(seed.value > 0) || !policy.mayAssign(key)) continue;
                if (seed.value > maxValue) {
                    result.overCap.put(key, seed.value);
                    continue;
                }
                offer(new Candidate(key, seed.tier, seed.value, seed.reason, false));
                if (seed.fixed) blocked.add(fixedMarker(key));
            }

            while (!queue.isEmpty()) {
                Candidate next = queue.poll();
                if (settled.containsKey(next.key)) continue;
                Candidate current = best.get(next.key);
                if (current != next) continue; // superseded by a better candidate
                settle(next);
            }

            for (Map.Entry<String, Candidate> entry : settled.entrySet()) {
                if (anchors.containsKey(entry.getKey())) continue;
                Candidate candidate = entry.getValue();
                result.values.put(entry.getKey(), new Value(candidate.tier, candidate.value, candidate.via, candidate.fromRecipe));
            }
            for (String key : settled.keySet()) result.overCap.remove(key);
            result.settled = settled.size();
            result.elapsedMillis = System.currentTimeMillis() - started;
            return result;
        }

        private static String fixedMarker(String key) {
            return "\u0000fixed\u0000" + key;
        }

        private boolean isFixedSeed(String key) {
            return blocked.contains(fixedMarker(key));
        }

        private void index() {
            for (CoreRecipe recipe : recipes) {
                if (recipe != null && recipe.fixed) fixedOutputs.add(recipe.output);
            }
            for (CoreRecipe recipe : recipes) {
                if (recipe == null || recipe.output == null) continue;
                result.recipesConsidered++;
                if (!recipe.consumesSomething()) {
                    // Only catalysts (a tool, an amulet, a mold): nothing is spent, so this cannot price the output.
                    result.recipesUnusable++;
                    continue;
                }
                if (fixedOutputs.contains(recipe.output) && !recipe.fixed) continue;

                RecipeState state = new RecipeState(recipe);
                for (int s = 0; s < recipe.slots.size(); s++) {
                    CoreRecipe.Slot slot = recipe.slots.get(s);
                    state.slotCost[s] = Double.POSITIVE_INFINITY;
                    state.slotTier[s] = Integer.MAX_VALUE;
                    if (slot.catalyst || slot.options.isEmpty()) {
                        state.slotReady[s] = true;
                        state.slotCost[s] = 0;
                        state.slotTier[s] = 0;
                        continue;
                    }
                    state.missingSlots++;
                    for (int o = 0; o < slot.options.size(); o++) {
                        CoreRecipe.Option option = slot.options.get(o);
                        watch(option.key, new Watch(state, s, o, ROLE_OPTION, option.amount));
                        if (option.remainder != null && !option.remainder.equals(option.key)) {
                            watch(option.remainder, new Watch(state, s, o, ROLE_REMAINDER, option.remainderAmount));
                        }
                    }
                }
                for (Map.Entry<String, Double> credit : recipe.credits.entrySet()) {
                    watch(credit.getKey(), new Watch(state, -1, -1, ROLE_CREDIT, credit.getValue()));
                }
            }
        }

        private void watch(String key, Watch watch) {
            List<Watch> list = watchers.get(key);
            if (list == null) {
                list = new ArrayList<Watch>(2);
                watchers.put(key, list);
            }
            list.add(watch);
        }

        private void offer(Candidate candidate) {
            if (settled.containsKey(candidate.key)) return;
            Candidate current = best.get(candidate.key);
            if (candidate.betterThan(current)) {
                best.put(candidate.key, candidate);
                queue.add(candidate);
            }
        }

        private void settle(Candidate candidate) {
            settled.put(candidate.key, candidate);
            List<Watch> list = watchers.get(candidate.key);
            if (list == null) return;
            for (Watch watch : list) {
                RecipeState state = watch.recipe;
                switch (watch.role) {
                    case ROLE_OPTION:
                        improveSlot(state, watch.slot, watch.option);
                        break;
                    case ROLE_REMAINDER:
                        CoreRecipe.Option option = state.recipe.slots.get(watch.slot).options.get(watch.option);
                        if (settled.containsKey(option.key)) improveSlot(state, watch.slot, watch.option);
                        break;
                    case ROLE_CREDIT:
                        state.credit += watch.amount * candidate.value;
                        break;
                    default:
                        break;
                }
                if (state.missingSlots == 0) evaluate(state);
            }
        }

        private void improveSlot(RecipeState state, int slotIndex, int optionIndex) {
            CoreRecipe.Option option = state.recipe.slots.get(slotIndex).options.get(optionIndex);
            Candidate value = settled.get(option.key);
            if (value == null) return;
            double cost = option.amount * value.value;
            if (option.remainder != null) {
                if (option.remainder.equals(option.key)) {
                    cost = Math.max(0, option.amount - option.remainderAmount) * value.value;
                } else {
                    Candidate back = settled.get(option.remainder);
                    if (back != null) cost -= option.remainderAmount * back.value;
                }
            }
            if (cost < 0) cost = 0;
            int tier = value.tier;
            boolean better = !state.slotReady[slotIndex]
                    || tier < state.slotTier[slotIndex]
                    || (tier == state.slotTier[slotIndex] && cost < state.slotCost[slotIndex]);
            if (!better) return;
            if (!state.slotReady[slotIndex]) {
                state.slotReady[slotIndex] = true;
                state.missingSlots--;
            }
            state.slotCost[slotIndex] = cost;
            state.slotTier[slotIndex] = tier;
        }

        private void evaluate(RecipeState state) {
            CoreRecipe recipe = state.recipe;
            String output = recipe.output;
            if (settled.containsKey(output) || anchors.containsKey(output) || blocked.contains(output)
                    || isFixedSeed(output) || !policy.mayAssign(output)) {
                return;
            }
            double total = 0;
            int tier = 0;
            for (int s = 0; s < state.slotCost.length; s++) {
                total += state.slotCost[s];
                if (state.slotTier[s] > tier) tier = state.slotTier[s];
            }
            total -= state.credit;
            if (!(total > 1e-9) || Double.isInfinite(total) || Double.isNaN(total)) return;
            double value = total / recipe.outputCount;
            if (value > maxValue) {
                Double previous = result.overCap.get(output);
                if (previous == null || value < previous) result.overCap.put(output, value);
                return;
            }
            result.overCap.remove(output);
            offer(new Candidate(output, tier, value, recipe.id, true));
        }
    }
}
