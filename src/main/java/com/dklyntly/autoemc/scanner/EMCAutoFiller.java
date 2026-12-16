package com.dklyntly.autoemc.scanner;

import com.dklyntly.autoemc.*;
import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.dklyntly.autoemc.logging.AutoEMCFileLogger;
import com.dklyntly.autoemc.mapper.EmcConversion;
import com.dklyntly.autoemc.mapper.EmcMapperRegistry;
import com.dklyntly.autoemc.nbt.NbtMaterialEmcCalculator;
import com.dklyntly.autoemc.nbt.NbtMaterialResolution;
import com.dklyntly.autoemc.nbt.NbtMaterialResolverRegistry;
import com.dklyntly.autoemc.core.CoreRecipe;
import com.dklyntly.autoemc.core.EmcSolver;
import com.dklyntly.autoemc.core.FilterRules;
import com.dklyntly.autoemc.core.JsonRecipeReader;
import com.dklyntly.autoemc.core.TagAliases;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.CraftingInventory;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.container.Container;
import net.minecraft.item.crafting.ICraftingRecipe;
import net.minecraft.item.crafting.ShapedRecipe;
import net.minecraft.resources.IResource;
import net.minecraft.resources.IResourceManager;
import net.minecraft.tags.ITag;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.registry.Registry;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import com.dklyntly.autoemc.storage.CustomEmcFileWriter;
import com.dklyntly.autoemc.storage.CustomEmcJsonEntry;
import com.dklyntly.autoemc.storage.ItemRegistryTracker;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import moze_intel.projecte.api.ProjectEAPI;
import moze_intel.projecte.api.proxy.IEMCProxy;
import net.minecraft.command.CommandSource;
import net.minecraft.command.Commands;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.item.EnchantedBookItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroup;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.Rarity;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.item.crafting.SmithingRecipe;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Util;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.event.server.FMLServerStartedEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * AutoEMC recipe engine (3.x).
 *
 * Pipeline:
 *  1. Sort items: ProjectE / manual / pack values are fixed anchors and never changed;
 *     protected namespaces (minecraft, projecte by default) and blacklisted items are skipped.
 *  2. Read every loaded recipe (crafting, smelting, smithing, machine recipes, mapper
 *     conversions). Tools and catalysts left in the grid are not charged.
 *  3. Give raw materials without a recipe an estimate (baseline, tag material, rarity).
 *  4. Solve all recipes at once with a cheapest-path solver: each item gets the cheapest
 *     recipe chain, exact chains always beat estimates, and loops (compress/decompress,
 *     tool cycles) can neither inflate nor deflate a value.
 *  5. Write only AutoEMC's own entries; anything edited by hand is left alone.
 */
public class EMCAutoFiller {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final int SOLVER_VERSION = 100;
    private static final int RELOAD_DELAY_TICKS = 20;
    private static final Path STATE_FILE =
            FMLPaths.CONFIGDIR.get().resolve("autoemc").resolve("recipe_solve_state.json");

    private static MinecraftServer server;
    private static ScanJob job;
    private static int reloadCountdown = -1;
    private static String lastStatus = "[AutoEMC] Waiting for server start.";

    @SubscribeEvent
    public static void onServerStarted(FMLServerStartedEvent event) {
        server = event.getServer();
        AutoEMCFileLogger.startSession("Server started — solver version " + SOLVER_VERSION);

        startScan(false, null);
    }

    private static void startScan(boolean force, String forcedReason) {
        if (!AutoEMCConfig.COMMON.enabled.get()) {
            announce("Skipped: AutoEMC is disabled.");
            return;
        }

        if (job != null) {
            announce("Skipped: an AutoEMC scan is already running.");
            return;
        }

        try {
            String migrated = AutoEMCConfig.migrate();
            if (migrated != null) {
                AutoEMC.LOGGER.info("AutoEMC: upgraded config to version {}{}", AutoEMCConfig.CURRENT_CONFIG_VERSION,
                        migrated.isEmpty() ? "" : " (" + migrated + ")");
            }
        } catch (RuntimeException error) {
            AutoEMC.LOGGER.warn("AutoEMC: config upgrade failed; continuing with current values", error);
        }

        IEMCProxy proxy = ProjectEAPI.getEMCProxy();
        if (proxy == null) {
            warn("Skipped: ProjectE's EMC proxy is unavailable.");
            return;
        }

        TreeSet<String> itemIds = new TreeSet<String>();
        List<Item> items = collectItems(itemIds);
        String registryHash = hashItemIds(itemIds);
        String signature = buildSignature(itemIds);
        SolveState previous = readState();

        boolean alreadyComplete = previous.completed
                && previous.solverVersion == SOLVER_VERSION
                && signature.equals(previous.scanSignature);

        if (alreadyComplete && !AutoEMCConfig.COMMON.alwaysRescan.get() && !force) {
            announce("Skipped: item registry and AutoEMC settings are unchanged; prior scan is complete.");
            return;
        }

        String reason;
        if (forcedReason != null && !forcedReason.trim().isEmpty()) {
            reason = forcedReason;
        } else if (previous.followUpPending && previous.solverVersion == SOLVER_VERSION) {
            reason = "follow-up check after AutoEMC removed old values";
        } else if (AutoEMCConfig.COMMON.alwaysRescan.get()) {
            reason = "alwaysRescan is enabled";
        } else if (previous.completed && previous.registryHash != null
                && !previous.registryHash.equals(registryHash)) {
            reason = "new or removed mods/items changed the registry";
        } else if (previous.completed) {
            reason = "AutoEMC settings or solver version changed";
        } else {
            reason = "no completed scan state was found";
        }

        boolean followUp = previous.followUpPending && previous.solverVersion == SOLVER_VERSION && !force;
        job = new ScanJob(proxy, items, itemIds, registryHash, signature, followUp);
        announce("Starting AutoEMC scan — " + reason + ". "
                        + "Step 1 of 5: checking existing ProjectE EMC for " + items.size() + " items.",
                "Starting a scan (" + reason + ") — checking " + items.size() + " items...");
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSource> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("autoemc")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("rescan")
                        .executes(context -> {
                            server = context.getSource().getServer();
                            AutoEMCFileLogger.startSession("Manual rescan requested - solver version " + SOLVER_VERSION);
                            startScan(true, "manual /autoemc rescan");
                            return 1;
                        }))
                .then(Commands.literal("explain")
                        .then(Commands.argument("item", StringArgumentType.greedyString())
                                .executes(context -> {
                                    String item = StringArgumentType.getString(context, "item").trim().toLowerCase(Locale.ROOT);
                                    String explanation = explain(item);
                                    context.getSource().sendSuccess(new StringTextComponent(explanation == null
                                            ? "[AutoEMC] No calculation is recorded for " + item + ". Run /autoemc rescan first."
                                            : "[AutoEMC] " + item + ": " + explanation), false);
                                    return explanation == null ? 0 : 1;
                                })))
                .then(Commands.literal("clear")
                        .executes(context -> {
                            if (job != null) {
                                context.getSource().sendFailure(new StringTextComponent("[AutoEMC] A scan is running; try again when it finishes."));
                                return 0;
                            }
                            int removed = CustomEmcFileWriter.clearOwned();
                            writeState(new SolveState());
                            context.getSource().sendSuccess(new StringTextComponent("[AutoEMC] Removed " + removed
                                    + " AutoEMC entries from custom_emc.json. Manual values were kept. Restart to apply;"
                                    + " AutoEMC will scan again on the next start."), true);
                            return removed;
                        })));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        ScanJob activeJob = job;
        if (activeJob != null) {
            try {
                long started = System.nanoTime();
                activeJob.tick();
                activeJob.afterTick(System.nanoTime() - started);
            } catch (Throwable error) {
                AutoEMC.LOGGER.error("AutoEMC: scan stopped unexpectedly.", error);
                AutoEMCFileLogger.error("Scan stopped unexpectedly.", error);
                warn("Scan stopped due to an error. Check config/autoemc/autoemc-debug.log.");
                job = null;
            }
        }

        if (reloadCountdown >= 0) {
            if (reloadCountdown == 0) {
                reloadCountdown = -1;
                if (server != null) {
                    announce("Running /reload. Restart remains safer for large modpacks.");
                    server.getCommands().performCommand(server.createCommandSourceStack(), "reload");
                }
            } else {
                reloadCountdown--;
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!AutoEMCConfig.COMMON.chatNotifications.get()) {
            return;
        }

        if (event.getPlayer() instanceof ServerPlayerEntity) {
            ((ServerPlayerEntity) event.getPlayer())
                    .sendMessage(formatChatMessage(lastStatus), Util.NIL_UUID);
        }
    }

    /**
     * Full-detail message. Always written to console + autoemc-debug.log.
     * Sent to chat as-is whenever chatNotifications is on — use this only for
     * events a player actually needs to see (start, stage summaries, done,
     * skip). For internal progress ticks and repeated per-pass updates, use
     * {@link #detail(String)} instead so chat doesn't get flooded.
     */
    private static void announce(String message) {
        announce(message, message);
    }

    /**
     * Same as {@link #announce(String)}, but lets chat show a shorter,
     * friendlier sentence than the one written to the log files. The chat
     * text must keep the same leading keyword (e.g. "Step 1/5", "Complete")
     * so {@link ChatTone#forMessage} still colors it correctly.
     */
    private static void announce(String logMessage, String chatMessage) {
        String logLine = "[AutoEMC] " + logMessage;
        AutoEMC.LOGGER.info(logLine);
        AutoEMCFileLogger.info(logLine);
        lastStatus = "[AutoEMC] " + chatMessage;
        sendChat(lastStatus);
    }

    /**
     * Low-priority status: always logged in full, but only shown in chat when
     * chatVerbosity is set to 2 (verbose). This covers percent-progress ticks
     * and repeated per-pass "N/50" updates, which are useful for debugging
     * but overwhelm chat during a normal scan.
     */
    private static void detail(String message) {
        lastStatus = "[AutoEMC] " + message;
        AutoEMC.LOGGER.info(lastStatus);
        AutoEMCFileLogger.info(lastStatus);
        if (AutoEMCConfig.COMMON.chatVerbosity.get() >= 2) {
            sendChat(lastStatus);
        }
    }

    private static void warn(String message) {
        lastStatus = "[AutoEMC] " + message;
        AutoEMC.LOGGER.warn(lastStatus);
        AutoEMCFileLogger.warn(lastStatus);
        sendChat(lastStatus);
    }

    /**
     * Chat is deliberately more visual than the log file:
     *
     * [AutoEMC] START ▶ ...
     * [AutoEMC] 1/6 CHECK » ...
     * [AutoEMC] DONE ✓ ...
     *
     * Console/latest.log and autoemc-debug.log keep the original plain text,
     * which makes them easy to search and copy.
     */
    private static void sendChat(String message) {
        if (server == null || !AutoEMCConfig.COMMON.chatNotifications.get()) {
            return;
        }

        String prefix = "[AutoEMC] ";
        String body = message != null && message.startsWith(prefix)
                ? message.substring(prefix.length())
                : String.valueOf(message);
        ChatTone tone = ChatTone.forMessage(body);

        // Minimal verbosity only shows the events a player truly needs:
        // scan start/skip, the final result, and anything gone wrong.
        // Per-stage summaries (1/6 CHECK, 2/6 RECIPES, ...) are skipped.
        if (AutoEMCConfig.COMMON.chatVerbosity.get() <= 0 && tone.isStageSummary) {
            return;
        }

        for (ServerPlayerEntity player : server.getPlayerList().getPlayers()) {
            player.sendMessage(formatChatMessage(message), Util.NIL_UUID);
        }
    }

    private static ITextComponent formatChatMessage(String fullMessage) {
        String prefix = "[AutoEMC] ";
        String body = fullMessage != null && fullMessage.startsWith(prefix)
                ? fullMessage.substring(prefix.length())
                : String.valueOf(fullMessage);

        ChatTone tone = ChatTone.forMessage(body);
        String cleanedBody = tone.removeStepPrefix(body);

        StringTextComponent root = new StringTextComponent("[AutoEMC]");
        root.withStyle(TextFormatting.DARK_AQUA, TextFormatting.BOLD);

        StringTextComponent label = new StringTextComponent(" " + tone.label + " ");
        label.withStyle(tone.labelColor, TextFormatting.BOLD);
        root.append(label);

        StringTextComponent marker = new StringTextComponent(tone.marker + " ");
        marker.withStyle(tone.labelColor, TextFormatting.BOLD);
        root.append(marker);

        StringTextComponent detail = new StringTextComponent(cleanedBody);
        detail.withStyle(tone.messageColor);
        root.append(detail);

        return root;
    }

    /**
     * A compact state badge gives the player the important information first.
     * Each of the six phases has a stable color, so it is easy to follow a
     * long scan without reading every word.
     */
    private enum ChatTone {
        START("START", "▶", TextFormatting.GOLD, TextFormatting.YELLOW, false),
        STEP_1("1/5 CHECK", "»", TextFormatting.AQUA, TextFormatting.WHITE, true),
        STEP_2("2/5 RECIPES", "»", TextFormatting.GOLD, TextFormatting.WHITE, true),
        STEP_3("3/5 ESTIMATES", "»", TextFormatting.GREEN, TextFormatting.WHITE, true),
        STEP_4("4/5 SOLVE", "»", TextFormatting.LIGHT_PURPLE, TextFormatting.WHITE, true),
        STEP_5("5/5 SAVE", "»", TextFormatting.YELLOW, TextFormatting.WHITE, true),
        DONE("DONE", "✓", TextFormatting.GREEN, TextFormatting.GREEN, false),
        RELOAD("RELOAD", "↻", TextFormatting.LIGHT_PURPLE, TextFormatting.LIGHT_PURPLE, false),
        WARNING("WARN", "!", TextFormatting.YELLOW, TextFormatting.YELLOW, false),
        ERROR("ERROR", "×", TextFormatting.RED, TextFormatting.RED, false),
        SKIPPED("SKIP", "—", TextFormatting.DARK_GRAY, TextFormatting.GRAY, false),
        INFO("INFO", "•", TextFormatting.GRAY, TextFormatting.WHITE, true);

        private final String label;
        private final String marker;
        private final TextFormatting labelColor;
        private final TextFormatting messageColor;
        private final boolean isStageSummary;

        ChatTone(String label, String marker, TextFormatting labelColor,
                 TextFormatting messageColor, boolean isStageSummary) {
            this.label = label;
            this.marker = marker;
            this.labelColor = labelColor;
            this.messageColor = messageColor;
            this.isStageSummary = isStageSummary;
        }

        private static ChatTone forMessage(String body) {
            if (body == null) {
                return INFO;
            }

            if (body.startsWith("Step 1/5")) {
                return STEP_1;
            }
            if (body.startsWith("Step 2/5")) {
                return STEP_2;
            }
            if (body.startsWith("Step 3/5")) {
                return STEP_3;
            }
            if (body.startsWith("Step 4/5")) {
                return STEP_4;
            }
            if (body.startsWith("Step 5/5")) {
                return STEP_5;
            }
            if (body.startsWith("Starting")) {
                return START;
            }
            if (body.startsWith("Complete") || body.startsWith("Completed")) {
                return DONE;
            }
            if (body.startsWith("Running /reload")) {
                return RELOAD;
            }
            if (body.startsWith("Skipped")) {
                return SKIPPED;
            }
            if (body.startsWith("Scan stopped") || body.startsWith("Failed")) {
                return ERROR;
            }
            if (body.startsWith("Only ") || body.startsWith("Warning")) {
                return WARNING;
            }

            return INFO;
        }

        private String removeStepPrefix(String body) {
            if (!body.startsWith("Step ")) {
                return body;
            }

            int separator = body.indexOf(" — ");
            if (separator < 0) {
                return body;
            }

            return body.substring(separator + 3);
        }
    }

    private enum Phase {
        PROJECTE_VALUES,
        LOAD_RECIPES,
        ESTIMATES,
        SOLVE,
        NBT_VARIANTS,
        WRITE
    }

    /** Estimate tiers. Lower is more trustworthy; see EmcSolver. */
    private static final int TIER_EXACT = 0;
    private static final int TIER_SOURCE_TAG = 1;
    private static final int TIER_SOURCE_GUESS = 2;
    private static final int TIER_CRAFTED_TAG = 3;
    private static final int TIER_CRAFTED_GUESS = 4;

    private static final ExecutorService SOLVER_THREAD = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "AutoEMC solver");
            thread.setDaemon(true);
            return thread;
        }
    });

    private static final Map<String, String> LAST_PROVENANCE = new HashMap<String, String>();
    private static final Map<String, List<String>> MAPPER_TAG_OPTIONS_CACHE = new HashMap<String, List<String>>();

    private static final class ScanJob {
        private final IEMCProxy proxy;
        private final List<Item> items;
        private final TreeSet<String> itemIds;
        private final String registryHash;
        private final String signature;
        private final BaselineRules baselineRules;
        private final TagFallbackRules tagFallbackRules;
        private final ScanFilters filters;
        /** custom_emc.json entries that belong to the player or pack (never changed). */
        private final Map<String, Long> manualValues = CustomEmcFileWriter.readManualValues();
        /** custom_emc.json entries that AutoEMC wrote and nobody edited since. */
        private final Map<String, Long> ownedValues = new HashMap<String, Long>();
        private final boolean followUp;

        /** Values AutoEMC must respect: ProjectE, manual and pack values. Zero means "deliberately no EMC". */
        private final Map<String, Long> anchors = new HashMap<String, Long>();
        /** Items AutoEMC may price. */
        private final Set<String> missing = new HashSet<String>();
        private final Map<String, EmcSolver.Seed> seeds = new HashMap<String, EmcSolver.Seed>();
        private final Set<String> recipeOutputs = new HashSet<String>();
        private final List<CoreRecipe> recipes = new ArrayList<CoreRecipe>();
        /** Owned entries that may be hiding a ProjectE value (only known after they are removed and ProjectE remaps). */
        private int ownedHidingNative = 0;

        private final Map<String, Long> generated = new HashMap<String, Long>();
        private final Map<String, String> provenance = new HashMap<String, String>();

        private final NbtScanStats nbtScanStats = new NbtScanStats();
        private Future<EmcSolver.Result> solving;
        private Phase phase = Phase.PROJECTE_VALUES;
        private int itemIndex = 0;
        private int unresolved = 0;
        private int estimated = 0;
        private int lastProgressPercent = -1;
        private int currentBatchSize;

        private ScanJob(IEMCProxy proxy, List<Item> items, TreeSet<String> itemIds,
                        String registryHash, String signature, boolean followUp) {
            this.proxy = proxy;
            this.items = items;
            this.itemIds = itemIds;
            this.registryHash = registryHash;
            this.signature = signature;
            this.followUp = followUp;
            this.baselineRules = BaselineRules.fromConfig();
            this.tagFallbackRules = TagFallbackRules.fromConfig();
            this.filters = ScanFilters.fromConfig();
            Map<String, Long> custom = CustomEmcFileWriter.readCustomValues();
            for (Map.Entry<String, Long> entry : readAutoGeneratedValues().entrySet()) {
                Long current = custom.get(entry.getKey());
                if (current != null && !manualValues.containsKey(entry.getKey())) {
                    ownedValues.put(entry.getKey(), current);
                }
            }
            this.currentBatchSize = AutoEMCConfig.COMMON.itemsPerTick.get();
        }

        private void tick() {
            switch (phase) {
                case PROJECTE_VALUES:
                    tickProjectEValues();
                    break;
                case LOAD_RECIPES:
                    tickLoadRecipes();
                    break;
                case ESTIMATES:
                    tickEstimates();
                    break;
                case SOLVE:
                    tickSolve();
                    break;
                case NBT_VARIANTS:
                    tickNbtVariants();
                    break;
                case WRITE:
                    tickWrite();
                    break;
                default:
                    break;
            }
        }

        private int batchSize() {
            if (!AutoEMCConfig.COMMON.adaptiveBatchSizing.get()) {
                currentBatchSize = AutoEMCConfig.COMMON.itemsPerTick.get();
            }
            return Math.max(1, currentBatchSize);
        }

        private void afterTick(long elapsedNanos) {
            if (!AutoEMCConfig.COMMON.adaptiveBatchSizing.get()) {
                return;
            }

            int configuredMax = AutoEMCConfig.COMMON.itemsPerTick.get();
            double targetMs = AutoEMCConfig.COMMON.adaptiveBatchTargetMs.get();
            double elapsedMs = elapsedNanos / 1_000_000.0;

            if (elapsedMs > targetMs && currentBatchSize > 1) {
                currentBatchSize = Math.max(1, currentBatchSize / 2);
            } else if (elapsedMs < targetMs * 0.5 && currentBatchSize < configuredMax) {
                currentBatchSize = Math.min(configuredMax, currentBatchSize + Math.max(1, currentBatchSize / 4));
            }
        }

        /**
         * Sorts every item into "known" (ProjectE, manual or pack value: never
         * touched) or "missing" (AutoEMC may price it). An entry in
         * custom_emc.json only belongs to AutoEMC while it still holds exactly
         * the value AutoEMC wrote; any edit makes it a manual value for good.
         */
        private void tickProjectEValues() {
            int end = Math.min(items.size(), itemIndex + batchSize());

            while (itemIndex < end) {
                Item item = items.get(itemIndex++);
                ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
                if (id == null) {
                    continue;
                }

                ItemStack stack = new ItemStack(item);
                if (stack.isEmpty()) {
                    continue;
                }

                classify(id.toString(), stack);
            }

            progress("Step 1/5 — Checking existing ProjectE EMC", itemIndex, items.size(), "items");

            if (itemIndex >= items.size()) {
                announce("Step 1/5 complete — " + anchors.size()
                                + " items already have an EMC decision; " + missing.size() + " can be priced by AutoEMC.",
                        "Step 1/5 — Checked items: " + missing.size() + " still need a value.");
                detail("Step 2/5 — Reading loaded recipes.");
                phase = Phase.LOAD_RECIPES;
            }
        }

        private void classify(String key, ItemStack stack) {
            Long manual = manualValues.get(key);
            if (manual != null) {
                // Manual custom_emc.json value (including an explicit 0): always respected, never rewritten.
                anchors.put(key, manual);
                provenance.put(key, "manual custom_emc.json value = " + manual);
                return;
            }
            boolean owned = ownedValues.containsKey(key);
            if (!filters.mayPrice(key, stack)) {
                if (owned) {
                    // An old AutoEMC entry on a protected item (diamond = 8, cobblestone = 16385...).
                    // It is removed; ProjectE's own value comes back after the next restart.
                    ownedHidingNative++;
                    provenance.put(key, "old AutoEMC value removed: " + filters.reason(key, stack));
                    return;
                }
                long live = proxy.getValue(stack);
                anchors.put(key, live > 0 ? live : 0L);
                if (live <= 0) provenance.put(key, "not priced: " + filters.reason(key, stack));
                return;
            }
            if (!owned) {
                long live = proxy.getValue(stack);
                if (live > 0) {
                    anchors.put(key, live);
                    return;
                }
            }
            Long fixedOverride = configuredLong(key, AutoEMCConfig.COMMON.fixedEmcOverrides.get());
            if (fixedOverride != null && fixedOverride.longValue() > 0L) {
                seeds.put(key, new EmcSolver.Seed(TIER_EXACT, fixedOverride.doubleValue(), "fixedEmcOverrides", true));
            }
            missing.add(key);
        }

        private void tickLoadRecipes() {
            recipes.clear();
            if (AutoEMCConfig.COMMON.solveRecipes.get()) {
                recipes.addAll(readRecipes(server, filters));
            }

            recipeOutputs.clear();
            int tools = 0;
            for (CoreRecipe recipe : recipes) {
                registerRecipeKey(recipe.output);
                for (CoreRecipe.Slot slot : recipe.slots) {
                    if (slot.catalyst) tools++;
                    for (CoreRecipe.Option option : slot.options) {
                        registerRecipeKey(option.key);
                        if (option.remainder != null) registerRecipeKey(option.remainder);
                    }
                }
                for (String credit : recipe.credits.keySet()) registerRecipeKey(credit);
                recipeOutputs.add(recipe.output);
            }

            int minRecipes = AutoEMCConfig.COMMON.minimumUsableRecipesBeforeFallback.get();
            if (AutoEMCConfig.COMMON.solveRecipes.get() && recipes.size() < minRecipes) {
                warn("Only " + recipes.size() + " usable recipes loaded; estimated values are blocked by the safety guard "
                        + "(minimum " + minRecipes + ").");
            } else {
                announce("Step 2/5 complete — " + recipes.size() + " recipes loaded; "
                                + tools + " tool/catalyst slots will not be charged.",
                        "Step 2/5 — Loaded " + recipes.size() + " recipes.");
            }

            itemIndex = 0;
            lastProgressPercent = -1;
            phase = Phase.ESTIMATES;
        }

        /** Keys that appear in recipes but are not registry items (NBT stacks): decide what they are. */
        private void registerRecipeKey(String key) {
            if (anchors.containsKey(key) || missing.contains(key)) return;
            Long manual = manualValues.get(key);
            if (manual != null) {
                anchors.put(key, manual);
            } else if (!filters.mayPrice(key, null)) {
                anchors.put(key, 0L);
            } else {
                missing.add(key);
            }
        }

        /**
         * Gives every missing item an estimate the solver may fall back on.
         * Estimates never beat an exact recipe chain; see EmcSolver tiers.
         */
        private void tickEstimates() {
            int end = Math.min(items.size(), itemIndex + batchSize());
            boolean allowed = AutoEMCConfig.COMMON.useFallbackForUnsolvable.get() && recipeRegistryHealthy();

            while (itemIndex < end) {
                Item item = items.get(itemIndex++);
                ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
                if (id == null) continue;
                String key = id.toString();
                if (!missing.contains(key) || seeds.containsKey(key)) continue;
                ItemStack stack = new ItemStack(item);
                if (stack.isEmpty()) continue;

                Long baseline = baselineRules.valueFor(stack);
                if (baseline != null && baseline.longValue() > 0) {
                    seeds.put(key, new EmcSolver.Seed(TIER_EXACT, baseline.doubleValue(), "baseline value", true));
                    continue;
                }
                if (!allowed) continue;
                EmcSolver.Seed seed = estimate(key, stack, !recipeOutputs.contains(key));
                if (seed != null) {
                    seeds.put(key, seed);
                    estimated++;
                }
            }

            progress("Step 3/5 — Estimating raw materials", itemIndex, items.size(), "items");

            if (itemIndex >= items.size()) {
                announce("Step 3/5 complete — " + estimated + " items have a fallback estimate; "
                                + "estimates are only used where no exact recipe chain exists.",
                        "Step 3/5 — Prepared estimates for raw materials.");
                startSolve();
            }
        }

        private EmcSolver.Seed estimate(String key, ItemStack stack, boolean source) {
            AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
            NbtMaterialResolution nbtMaterial = NbtMaterialResolverRegistry.resolve(stack, cfg);
            Long nbtValue = NbtMaterialEmcCalculator.valueFor(nbtMaterial, cfg);
            if (nbtValue != null && nbtValue.longValue() > 0L) {
                return new EmcSolver.Seed(source ? TIER_SOURCE_TAG : TIER_CRAFTED_TAG, nbtValue, "NBT material resolver", false);
            }
            if (isProtectedCheapFallback(stack, cfg)) {
                return source && cfg.giveCreativeNoRecipeItemsOneEmc.get()
                        ? new EmcSolver.Seed(TIER_CRAFTED_GUESS + 1, 1, "creative/no-recipe item", false) : null;
            }
            Long tagValue = tagFallbackRules.valueFor(stack);
            if (tagValue != null && tagValue > 0) {
                return new EmcSolver.Seed(source ? TIER_SOURCE_TAG : TIER_CRAFTED_TAG, Math.max(cfg.minimumEmc.get(), tagValue),
                        "tag material estimate", false);
            }
            return new EmcSolver.Seed(source ? TIER_SOURCE_GUESS : TIER_CRAFTED_GUESS, rarityEstimate(stack),
                    "rarity estimate", false);
        }

        private void startSolve() {
            final Map<String, Long> anchorCopy = new HashMap<String, Long>(anchors);
            final Map<String, EmcSolver.Seed> seedCopy = new HashMap<String, EmcSolver.Seed>(seeds);
            final List<CoreRecipe> recipeCopy = new ArrayList<CoreRecipe>(recipes);
            final Set<String> assignable = new HashSet<String>(missing);
            final double cap = AutoEMCConfig.COMMON.maxGeneratedEmc.get();
            detail("Step 4/5 — Solving " + recipeCopy.size() + " recipes for " + assignable.size() + " items.");
            solving = SOLVER_THREAD.submit(new Callable<EmcSolver.Result>() {
                @Override
                public EmcSolver.Result call() {
                    return EmcSolver.solve(anchorCopy, seedCopy, recipeCopy, new EmcSolver.Policy() {
                        @Override
                        public boolean mayAssign(String key) {
                            return assignable.contains(key);
                        }
                    }, cap);
                }
            });
            phase = Phase.SOLVE;
        }

        private void tickSolve() {
            if (!solving.isDone()) return;
            EmcSolver.Result result;
            try {
                result = solving.get();
            } catch (Exception error) {
                throw new IllegalStateException("EMC solver failed; no EMC files were changed", error);
            }
            int fromRecipes = 0;
            int fromEstimates = 0;
            long warnAt = AutoEMCConfig.COMMON.highEmcWarningThreshold.get();
            for (Map.Entry<String, EmcSolver.Value> entry : result.values.entrySet()) {
                String key = entry.getKey();
                EmcSolver.Value value = entry.getValue();
                long whole = value.whole();
                if (whole <= 0) {
                    provenance.put(key, "worth less than 1 EMC (" + value + "); left unpriced");
                    continue;
                }
                setGenerated(key, whole);
                provenance.put(key, (value.fromRecipe ? "recipe " : "") + value.via
                        + (value.tier == TIER_EXACT ? "" : " (uses estimated inputs, tier " + value.tier + ")") + " = " + whole);
                if (value.fromRecipe && value.tier == TIER_EXACT) fromRecipes++; else fromEstimates++;
                if (warnAt > 0 && whole >= warnAt) {
                    AutoEMCFileLogger.warn("[AutoEMC] HIGH-EMC " + key + " = " + whole + " via " + value.via);
                }
            }
            for (Map.Entry<String, Double> entry : result.overCap.entrySet()) {
                provenance.put(entry.getKey(), "cheapest chain costs " + Math.round(entry.getValue())
                        + " EMC, above maxGeneratedEmc; left unpriced");
                AutoEMCFileLogger.warn("[AutoEMC] OVER-CAP " + entry.getKey() + " would cost " + Math.round(entry.getValue()));
            }
            unresolved = 0;
            for (String key : missing) {
                if (!generated.containsKey(key)) unresolved++;
            }
            announce("Step 4/5 complete — " + fromRecipes + " values from exact recipe chains, " + fromEstimates
                            + " from estimates, " + unresolved + " left unpriced (solved in " + result.elapsedMillis + " ms).",
                    "Step 4/5 — Priced " + (fromRecipes + fromEstimates) + " items.");
            solving = null;
            itemIndex = 0;
            lastProgressPercent = -1;
            phase = (AutoEMCConfig.COMMON.scanNbtVariants.get() || AutoEMCConfig.COMMON.runNbtPassAfterBasicPass.get())
                    ? Phase.NBT_VARIANTS : Phase.WRITE;
        }

        /** Optional: material-NBT variants (Avaritia singularities and similar) get their own entries. */
        private void tickNbtVariants() {
            int end = Math.min(items.size(), itemIndex + batchSize());
            int cap = AutoEMCConfig.COMMON.maxNbtVariantsPerItem.get();
            while (itemIndex < end) {
                Item item = items.get(itemIndex++);
                ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
                if (id == null) continue;
                String baseKey = id.toString();
                if (!missing.contains(baseKey) && !anchors.containsKey(baseKey)) continue;
                if (Long.valueOf(0L).equals(anchors.get(baseKey)) && !NbtMaterialResolverRegistry.ownedItemIds(AutoEMCConfig.COMMON).contains(id)) continue;
                List<ItemStack> stacks = new ArrayList<ItemStack>(NbtMaterialResolverRegistry.synthesizeStacks(id, AutoEMCConfig.COMMON));
                stacks.addAll(collectStacks(item, true, cap, nbtScanStats));
                for (ItemStack stack : stacks) {
                    if (stack == null || stack.isEmpty() || !stack.hasTag()) continue;
                    String entryId = stackToNss(stack);
                    if (entryId.equals(baseKey) || generated.containsKey(entryId)) continue;
                    if (proxy.getValue(stack) > 0 && !ownedValues.containsKey(entryId)) continue;
                    if (manualValues.containsKey(entryId)) continue;
                    NbtMaterialResolution material = NbtMaterialResolverRegistry.resolve(stack, AutoEMCConfig.COMMON);
                    Long value = NbtMaterialEmcCalculator.valueFor(material, AutoEMCConfig.COMMON);
                    if (value == null || value <= 0L) continue;
                    setGenerated(entryId, value);
                    provenance.put(entryId, "NBT material resolver = " + value);
                }
            }
            progress("Step 4/5 — Pricing NBT variants", itemIndex, items.size(), "items");
            if (itemIndex >= items.size()) phase = Phase.WRITE;
        }

        private void tickWrite() {
            List<CustomEmcJsonEntry> output = new ArrayList<CustomEmcJsonEntry>();
            for (Map.Entry<String, Long> entry : generated.entrySet()) {
                if (entry.getValue() != null && entry.getValue() > 0) output.add(new CustomEmcJsonEntry(entry.getKey(), entry.getValue()));
            }

            // Every AutoEMC-owned entry that this scan did not produce again is removed.
            // That repairs values written by older versions (diamond = 8, cobblestone = 16385, ...).
            int changed = CustomEmcFileWriter.mergeAndWrite(output);

            // Old entries can hide ProjectE's own values (and ProjectE values derived from them).
            // Those are only visible after a restart, so the next start runs one follow-up scan.
            boolean needsFollowUp = !followUp && changed > 0 && (ownedHidingNative > 0 || !ownedValues.isEmpty());

            SolveState state = new SolveState();
            state.registryHash = registryHash;
            state.scanSignature = signature;
            state.solverVersion = SOLVER_VERSION;
            state.completed = !needsFollowUp;
            state.followUpPending = needsFollowUp;
            state.knownProjectEValues = anchors.size();
            state.missingNormalItems = missing.size();
            state.recipeCount = recipes.size();
            state.recipeSolvedEntries = generated.size();
            state.unresolvedNormalItems = unresolved;
            state.writtenEntries = changed;
            writeState(state);

            ItemRegistryTracker.writeKnown(itemIds);
            LAST_PROVENANCE.clear();
            LAST_PROVENANCE.putAll(provenance);
            writeProvenance(provenance);
            job = null;

            if (changed > 0) {
                String followUpNote = needsFollowUp ? " One more automatic check runs after the restart." : "";
                if (AutoEMCConfig.COMMON.reloadProjectEAfterWrite.get()) {
                    announce("Complete — wrote, updated or removed " + changed
                            + " AutoEMC entries. /reload runs in one second; restart is still preferred." + followUpNote);
                    reloadCountdown = RELOAD_DELAY_TICKS;
                } else {
                    announce("Complete — wrote, updated or removed " + changed
                            + " AutoEMC entries. Restart Minecraft/server to load them." + followUpNote);
                }
            } else {
                announce("Complete — no AutoEMC entries needed to change.");
            }
        }

        private boolean recipeRegistryHealthy() {
            return !AutoEMCConfig.COMMON.solveRecipes.get()
                    || recipes.size() >= AutoEMCConfig.COMMON.minimumUsableRecipesBeforeFallback.get();
        }

        private void setGenerated(String itemId, long value) {
            if (value <= 0 || value == Long.MAX_VALUE) return;
            generated.put(itemId, value);

            if (AutoEMCConfig.COMMON.logAddedItems.get()) {
                AutoEMC.LOGGER.info("AutoEMC: {} -> {}", itemId, value);
            }
        }

        private void progress(String task, int done, int total, String unit) {
            int safeTotal = Math.max(1, total);
            int percent = (int) ((done * 100L) / safeTotal);
            int interval = AutoEMCConfig.COMMON.progressUpdatePercent.get();

            if (percent == lastProgressPercent) {
                return;
            }
            if (percent < 100 && lastProgressPercent >= 0
                    && percent < lastProgressPercent + interval) {
                return;
            }

            lastProgressPercent = percent;
            int left = Math.max(0, total - done);
            detail(task + " — " + percent + "% (" + done + "/" + total + " "
                    + unit + ", " + left + " remaining).");
        }
    }

    private static Long configuredLong(String key, List<? extends String> entries) {
        for (String entry : entries) {
            if (entry == null) continue;
            int separator = entry.lastIndexOf('=');
            if (separator <= 0) continue;
            if (!entry.substring(0, separator).trim().equalsIgnoreCase(key)) continue;
            try {
                return Long.valueOf(Long.parseLong(entry.substring(separator + 1).trim()));
            } catch (NumberFormatException ignored) {
                AutoEMC.LOGGER.warn("AutoEMC: ignored invalid value '{}'.", entry);
            }
        }
        return null;
    }

    private static List<CoreRecipe> readRecipes(MinecraftServer server, ScanFilters filters) {
        List<CoreRecipe> result = new ArrayList<CoreRecipe>();
        int generic = 0;
        int skipped = 0;

        try {
            for (IRecipe<?> recipe : server.getRecipeManager().getRecipes()) {
                String id = recipeId(recipe);
                String type = recipeTypeId(recipe);
                if (filters.skipRecipe(id, type)) {
                    skipped++;
                    continue;
                }
                CoreRecipe data = toCoreRecipe(recipe, id, type);
                if (data == null && AutoEMCConfig.COMMON.readGenericMachineRecipes.get() && !recipe.isSpecial()) {
                    data = genericRecipe(server, id, type);
                    if (data != null) generic++;
                }
                if (data != null) {
                    result.add(data);
                }
            }
        } catch (Throwable error) {
            AutoEMC.LOGGER.warn("AutoEMC: failed to read loaded recipes.", error);
            throw new IllegalStateException("Unable to read recipes; refusing to scan", error);
        }

        List<CoreRecipe> mapperRecipes = readMapperConversions();
        if (!mapperRecipes.isEmpty()) {
            result.addAll(mapperRecipes);
            AutoEMCFileLogger.info("[AutoEMC] Added " + mapperRecipes.size()
                    + " bundled mapper conversion(s) to recipe solving.");
        }
        AutoEMCFileLogger.info("[AutoEMC] Recipes: " + result.size() + " usable, " + generic
                + " read from machine-recipe JSON, " + skipped + " skipped by recipeBlacklist/ignoredRecipePatterns.");

        return result;
    }

    private static List<CoreRecipe> readMapperConversions() {
        List<CoreRecipe> result = new ArrayList<CoreRecipe>();
        for (EmcConversion conversion : EmcMapperRegistry.collect(AutoEMCConfig.COMMON)) {
            CoreRecipe recipe = mapperConversionToRecipe(conversion);
            if (recipe != null) {
                result.add(recipe);
            }
        }
        return result;
    }

    private static CoreRecipe mapperConversionToRecipe(EmcConversion conversion) {
        if (conversion == null || conversion.inputs == null || conversion.inputs.isEmpty()
                || !isKnownItemId(conversion.output)) return null;
        CoreRecipe recipe = new CoreRecipe(conversion.mapperId + ":" + conversion.conversionId, "mapper",
                conversion.output.toLowerCase(Locale.ROOT), Math.max(1, conversion.outputCount));
        for (EmcConversion.Input input : conversion.inputs) {
            int count = input == null ? 0 : input.count;
            if (count <= 0 || count > 4096) return null;
            List<String> options = mapperIngredient(input.type, input.id);
            if (options == null || options.isEmpty()) return null;
            CoreRecipe.Slot slot = recipe.addSlot();
            for (String option : options) slot.option(option, count);
        }
        return recipe;
    }

    private static List<String> mapperIngredient(String type, String id) {
        if ("item".equals(type)) {
            if (!isKnownItemId(id)) return null;
            List<String> single = new ArrayList<String>();
            single.add(id.toLowerCase(Locale.ROOT));
            return single;
        }
        if ("tag".equals(type)) {
            return tagOptions(id);
        }
        return null;
    }

    /** Items in an item tag. {@code forge:} and {@code c:} spellings are both tried. */
    private static List<String> tagOptions(String rawTag) {
        String key = rawTag.toLowerCase(Locale.ROOT);
        if (key.startsWith("#")) key = key.substring(1);
        List<String> cached = MAPPER_TAG_OPTIONS_CACHE.get(key);
        if (cached != null) {
            return cached;
        }

        List<String> options = new ArrayList<String>();
        for (String candidate : TagAliases.candidates(key, false)) {
            ResourceLocation tag = ResourceLocation.tryParse(candidate);
            if (tag == null) continue;
            for (Item item : itemsInTag(tag)) {
                ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(item);
                if (itemId != null && !options.contains(itemId.toString())) options.add(itemId.toString());
            }
            if (!options.isEmpty()) break;
        }

        MAPPER_TAG_OPTIONS_CACHE.put(key, options);
        return options;
    }

    private static boolean isKnownItemId(String rawId) {
        ResourceLocation id = rawId == null ? null : ResourceLocation.tryParse(rawId);
        return id != null && ForgeRegistries.ITEMS.containsKey(id);
    }

    private static CoreRecipe toCoreRecipe(IRecipe<?> recipe, String id, String type) {
        try {
            if (recipe.isSpecial()) {
                return null;
            }

            ItemStack result = recipeResult(recipe);
            if (result == null || result.isEmpty() || ForgeRegistries.ITEMS.getKey(result.getItem()) == null) {
                return null;
            }

            List<Ingredient> rawIngredients;
            if (recipe instanceof SmithingRecipe) {
                rawIngredients = getSmithingIngredients((SmithingRecipe) recipe);
                if (rawIngredients == null) {
                    return null;
                }
            } else {
                rawIngredients = new ArrayList<Ingredient>(recipe.getIngredients());
            }

            Map<Integer, ItemStack> remainders = craftingRemainders(recipe, rawIngredients);
            boolean crafting = recipe instanceof ICraftingRecipe;
            boolean outputIsTool = result.isDamageableItem();
            CoreRecipe data = new CoreRecipe(id, type, stackToNss(result), Math.max(1, result.getCount()));

            for (int index = 0; index < rawIngredients.size(); index++) {
                Ingredient ingredient = rawIngredients.get(index);
                // Empty slots are shaped-recipe padding, not a cost.
                if (ingredient == null || ingredient.isEmpty()) {
                    continue;
                }
                CoreRecipe.Slot slot = toSlot(ingredient, remainders.get(index), crafting, outputIsTool);
                if (slot == null) {
                    return null;
                }
                data.slots.add(slot);
            }

            if (data.slots.isEmpty()) {
                return null;
            }
            if (recipe instanceof SmithingRecipe) {
                AutoEMCFileLogger.smithingRecipe(data.output, data.toString());
            }
            return data;
        } catch (Throwable error) {
            // A bad custom recipe must not stop all other recipes.
            AutoEMC.LOGGER.debug("AutoEMC: skipped recipe {} after {}.", id, error.getClass().getSimpleName());
            AutoEMCFileLogger.warn("Skipped recipe " + id + " after " + error.getClass().getSimpleName() + ".");
            return null;
        }
    }

    /**
     * Asks a crafting recipe what it leaves in the grid. Mods that keep a tool,
     * knife, hammer or amulet in the grid report it here even when the item
     * itself has no crafting remainder (GitHub #2, #5).
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<Integer, ItemStack> craftingRemainders(IRecipe<?> recipe, List<Ingredient> ingredients) {
        Map<Integer, ItemStack> result = new HashMap<Integer, ItemStack>();
        if (!(recipe instanceof ICraftingRecipe) || ingredients.isEmpty() || ingredients.size() > 9) return result;
        try {
            int width;
            int height;
            if (recipe instanceof ShapedRecipe) {
                width = ((ShapedRecipe) recipe).getWidth();
                height = ((ShapedRecipe) recipe).getHeight();
            } else {
                width = Math.min(3, ingredients.size());
                height = (ingredients.size() + width - 1) / width;
            }
            CraftingInventory grid = newCraftingGrid(width, height);
            for (int i = 0; i < width * height; i++) {
                Ingredient ingredient = i < ingredients.size() ? ingredients.get(i) : Ingredient.EMPTY;
                ItemStack[] stacks = ingredient == null ? new ItemStack[0] : ingredient.getItems();
                if (stacks.length > 0) {
                    ItemStack single = stacks[0].copy();
                    single.setCount(1);
                    grid.setItem(i, single);
                }
            }
            List<ItemStack> remaining = ((IRecipe) recipe).getRemainingItems(grid);
            for (int i = 0; i < remaining.size() && i < ingredients.size(); i++) {
                ItemStack left = remaining.get(i);
                if (left != null && !left.isEmpty()) result.put(i, left);
            }
        } catch (Throwable ignored) {
            // Some recipes need a real player or level; fall back to per-item remainders.
        }
        return result;
    }

    private static CoreRecipe.Slot toSlot(Ingredient ingredient, ItemStack gridRemainder, boolean crafting, boolean outputIsTool) {
        CoreRecipe.Slot slot = new CoreRecipe.Slot();
        boolean allCatalysts = true;
        boolean any = false;
        List<? extends String> reusable = AutoEMCConfig.COMMON.reusableCatalystPatterns.get();

        for (ItemStack stack : ingredient.getItems()) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (id == null) {
                continue;
            }
            any = true;
            String option = stackToNss(stack);
            double amount = Math.max(1, Math.min(64, stack.getCount()));

            ItemStack remainder = containerItem(stack);
            if ((remainder == null || remainder.isEmpty()) && gridRemainder != null && !gridRemainder.isEmpty()
                    && gridRemainder.getItem() == stack.getItem()) {
                remainder = gridRemainder;
            }
            boolean keptInGrid = remainder != null && !remainder.isEmpty() && remainder.getItem() == stack.getItem();
            boolean tool = crafting && !outputIsTool && stack.isDamageableItem() && stack.getMaxStackSize() == 1
                    && AutoEMCConfig.COMMON.treatDamageableIngredientsAsTools.get();
            boolean catalyst = keptInGrid || tool || matchesAny(id.toString(), reusable);
            if (!catalyst) allCatalysts = false;

            if (catalyst) {
                slot.option(option, amount, option, amount);
            } else if (remainder != null && !remainder.isEmpty() && ForgeRegistries.ITEMS.getKey(remainder.getItem()) != null) {
                slot.option(option, amount, stackToNss(remainder), Math.max(1, remainder.getCount()));
            } else {
                slot.option(option, amount);
            }
        }

        if (!any) {
            return null;
        }
        slot.catalyst = allCatalysts;
        return slot;
    }

    private static boolean matchesAny(String itemId, List<? extends String> fragments) {
        String id = itemId.toLowerCase(Locale.ROOT);
        for (String fragment : fragments) {
            if (fragment == null) continue;
            String normalized = fragment.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty() && id.contains(normalized)) return true;
        }
        return false;
    }

    /** Reads a machine recipe that hides its inputs from Recipe#getIngredients through its datapack JSON. */
    private static CoreRecipe genericRecipe(MinecraftServer server, String id, String type) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) return null;
        try {
            JsonObject json = readRecipeJson(server, location);
            if (json == null) return null;
            return fromParsedJson(id, type, JsonRecipeReader.read(json));
        } catch (Throwable error) {
            return null;
        }
    }

    private static CoreRecipe fromParsedJson(String id, String type, JsonRecipeReader.Parsed parsed) {
        if (parsed == null || !isKnownItemId(parsed.output)) return null;
        CoreRecipe recipe = new CoreRecipe(id, type, parsed.output, parsed.outputCount);
        for (List<JsonRecipeReader.Ref> refs : parsed.slots) {
            CoreRecipe.Slot slot = recipe.addSlot();
            for (JsonRecipeReader.Ref ref : refs) {
                if (ref.tag) {
                    for (String option : tagOptions(ref.id)) slot.option(option, ref.count);
                } else if (isKnownItemId(ref.id)) {
                    slot.option(ref.id, ref.count);
                }
            }
            if (slot.options.isEmpty()) return null;
        }
        return recipe.slots.isEmpty() ? null : recipe;
    }

    private static long rarityEstimate(ItemStack stack) {
        AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
        long base = cfg.commonBase.get();

        Rarity rarity = stack.getRarity();
        if (rarity == Rarity.UNCOMMON) {
            base = cfg.uncommonBase.get();
        } else if (rarity == Rarity.RARE) {
            base = cfg.rareBase.get();
        } else if (rarity == Rarity.EPIC) {
            base = cfg.epicBase.get();
        }

        double multiplier = 1.0;
        int maxStack = stack.getMaxStackSize();

        if (maxStack <= 1) {
            multiplier = cfg.unstackableMultiplier.get();
        } else if (maxStack < cfg.lowStackThreshold.get()) {
            multiplier = cfg.lowStackMultiplier.get();
        }

        double durabilityBonus = stack.getMaxDamage() > 0
                ? stack.getMaxDamage() * cfg.durabilityPerPoint.get()
                : 0.0;

        return Math.max(cfg.minimumEmc.get(), Math.round(base * multiplier + durabilityBonus));
    }

    private static final Path PROVENANCE_FILE =
            FMLPaths.CONFIGDIR.get().resolve("autoemc").resolve("last_scan_explained.json");

    private static void writeProvenance(Map<String, String> provenance) {
        try {
            Files.createDirectories(PROVENANCE_FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(PROVENANCE_FILE)) {
                GSON.toJson(new TreeMap<String, String>(provenance), writer);
            }
        } catch (IOException | RuntimeException error) {
            AutoEMC.LOGGER.warn("AutoEMC: could not save scan explanations.", error);
        }
    }

    @SuppressWarnings("unchecked")
    private static String explain(String item) {
        if (LAST_PROVENANCE.isEmpty() && Files.exists(PROVENANCE_FILE)) {
            try (Reader reader = Files.newBufferedReader(PROVENANCE_FILE)) {
                Map<String, String> saved = GSON.fromJson(reader, Map.class);
                if (saved != null) LAST_PROVENANCE.putAll(saved);
            } catch (IOException | RuntimeException ignored) {
                // Nothing to explain.
            }
        }
        return LAST_PROVENANCE.get(item);
    }

    /** Which items AutoEMC may price: protected namespaces, black/whitelists and noEmcPatterns (GitHub #4). */
    private static final class ScanFilters {
        private final Set<String> protectedNamespaces = new HashSet<String>();
        private final FilterRules blacklist;
        private final FilterRules whitelist;
        private final FilterRules recipeBlacklist;
        private final FilterRules noEmc;

        private ScanFilters() {
            AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
            for (String namespace : cfg.protectedNamespaces.get()) {
                if (namespace != null && !namespace.trim().isEmpty()) protectedNamespaces.add(namespace.trim().toLowerCase(Locale.ROOT));
            }
            blacklist = FilterRules.parse(cfg.itemBlacklist.get());
            whitelist = FilterRules.parse(cfg.itemWhitelist.get());
            List<String> recipes = new ArrayList<String>(cfg.recipeBlacklist.get());
            for (String legacy : cfg.ignoredRecipePatterns.get()) recipes.add(legacy.replace("*", ""));
            recipeBlacklist = FilterRules.parse(recipes);
            noEmc = FilterRules.parse(cfg.noEmcPatterns.get());
        }

        static ScanFilters fromConfig() {
            return new ScanFilters();
        }

        boolean mayPrice(String key, ItemStack stack) {
            return reason(key, stack) == null;
        }

        String reason(String key, final ItemStack stack) {
            String id = FilterRules.baseId(key);
            int colon = id.indexOf(':');
            String namespace = colon < 0 ? "" : id.substring(0, colon);
            if (protectedNamespaces.contains(namespace)) return "protectedNamespaces contains " + namespace;
            FilterRules.TagLookup tags = new FilterRules.TagLookup() {
                @Override
                public List<String> tagsOf(String itemId) {
                    return ScanFilters.tagsOf(itemId, stack);
                }
            };
            if (noEmc.matchesItem(key, tags)) return "noEmcPatterns";
            if (blacklist.matchesItem(key, tags)) return "itemBlacklist";
            if (!whitelist.isEmpty() && !whitelist.matchesItem(key, tags)) return "not in itemWhitelist";
            return null;
        }

        boolean skipRecipe(String id, String type) {
            return recipeBlacklist.matchesRecipe(id, type);
        }

        private static List<String> tagsOf(String itemId, ItemStack stack) {
            List<String> result = new ArrayList<String>();
            Item item = stack == null ? null : stack.getItem();
            if (item == null) {
                ResourceLocation location = ResourceLocation.tryParse(itemId);
                if (location == null || !ForgeRegistries.ITEMS.containsKey(location)) return result;
                item = ForgeRegistries.ITEMS.getValue(location);
            }
            for (ResourceLocation tag : tagIdsOf(item)) result.add(tag.toString());
            return result;
        }
    }

    // ---- Minecraft 1.16.5 specifics -------------------------------------------------------

    private static ItemStack recipeResult(IRecipe<?> recipe) {
        return recipe.getResultItem();
    }

    private static CraftingInventory newCraftingGrid(int width, int height) {
        Container menu = new Container(null, -1) {
            @Override
            public boolean stillValid(PlayerEntity player) {
                return false;
            }

            @Override
            public void slotsChanged(IInventory inventory) {
            }
        };
        return new CraftingInventory(menu, width, height);
    }

    private static ItemStack containerItem(ItemStack stack) {
        return stack.hasContainerItem() ? stack.getContainerItem() : ItemStack.EMPTY;
    }

    private static String recipeTypeId(IRecipe<?> recipe) {
        try {
            ResourceLocation type = Registry.RECIPE_TYPE.getKey(recipe.getType());
            return type == null ? "" : type.toString();
        } catch (RuntimeException error) {
            return "";
        }
    }

    private static List<Item> itemsInTag(ResourceLocation tag) {
        List<Item> result = new ArrayList<Item>();
        ITag<Item> found = ItemTags.getAllTags().getTag(tag);
        if (found != null) result.addAll(found.getValues());
        return result;
    }

    private static List<ResourceLocation> tagIdsOf(Item item) {
        return new ArrayList<ResourceLocation>(item.getTags());
    }

    private static JsonObject readRecipeJson(MinecraftServer server, ResourceLocation id) throws IOException {
        ResourceLocation file = new ResourceLocation(id.getNamespace(), "recipes/" + id.getPath() + ".json");
        IResourceManager manager = server.getDataPackRegistries().getResourceManager();
        if (!manager.hasResource(file)) return null;
        try (IResource resource = manager.getResource(file);
             Reader reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8)) {
            JsonElement element = new JsonParser().parse(reader);
            return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
        }
    }

    private static boolean isProtectedCheapFallback(ItemStack stack, AutoEMCConfig.Common cfg) {
        String itemId = stackToNss(stack).toLowerCase(Locale.ROOT);
        int nbtIndex = itemId.indexOf('{');
        if (nbtIndex >= 0) {
            itemId = itemId.substring(0, nbtIndex);
        }
        if (itemId.contains("creative") || itemId.contains("infinity")) {
            return true;
        }
        for (String pattern : cfg.protectedCheapFallbackPatterns.get()) {
            if (pattern == null) {
                continue;
            }
            String normalized = pattern.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty() && itemId.contains(normalized)) {
                return true;
            }
        }
        return false;
    }

    private static String recipeId(IRecipe<?> recipe) {
        try {
            ResourceLocation id = recipe.getId();
            if (id != null) {
                return id.toString();
            }
        } catch (Throwable ignored) {
            // Fall through to a class name so diagnostics still have a target.
        }
        return recipe == null ? "<null>" : recipe.getClass().getName();
    }


    /**
     * Forge 1.16.5 exposes the SmithingRecipe base/addition fields internally.
     * Their order does not matter for EMC because both ingredients are added.
     * Reflection by type keeps this compatible with both mapped development
     * names and production-obfuscated field names.
     */
    private static List<Ingredient> getSmithingIngredients(SmithingRecipe recipe) {
        List<Ingredient> ingredients = new ArrayList<Ingredient>();

        try {
            for (Field field : recipe.getClass().getDeclaredFields()) {
                if (!Ingredient.class.isAssignableFrom(field.getType())) {
                    continue;
                }

                field.setAccessible(true);
                Object value = field.get(recipe);

                if (value instanceof Ingredient) {
                    Ingredient ingredient = (Ingredient) value;
                    if (!ingredient.isEmpty()) {
                        ingredients.add(ingredient);
                    }
                }
            }
        } catch (Throwable error) {
            AutoEMC.LOGGER.warn("AutoEMC: could not read a Smithing Table recipe's base/addition ingredients.", error);
            AutoEMCFileLogger.error("Could not read Smithing Table base/addition ingredients.", error);
            return null;
        }

        // A standard 1.16.5 Smithing Table recipe has exactly base + addition.
        if (ingredients.size() != 2) {
            if (ingredients.size() < 2) {
                AutoEMC.LOGGER.warn("AutoEMC: skipped a Smithing Table recipe because both base and addition inputs were not available.");
                AutoEMCFileLogger.warn("Skipped a Smithing Table recipe: fewer than two usable inputs were found.");
            } else {
                AutoEMC.LOGGER.warn("AutoEMC: skipped a Smithing Table recipe because more than two ingredient fields were found.");
                AutoEMCFileLogger.warn("Skipped a Smithing Table recipe: more than two Ingredient fields were found.");
            }
            return null;
        }

        return ingredients;
    }


    private static List<ItemStack> collectStacks(Item item, boolean includeNbtVariants,
                                                int nbtVariantCap, NbtScanStats stats) {
        List<ItemStack> stacks = new ArrayList<ItemStack>();

        if (includeNbtVariants) {
            ItemGroup group = item.getItemCategory();
            if (group != null || item instanceof EnchantedBookItem) {
                try {
                    NonNullList<ItemStack> variants = NonNullList.create();
                    long start = System.nanoTime();
                    stats.items++;
                    try {
                        item.fillItemCategory(group, variants);
                    } finally {
                        stats.collectionNanos += System.nanoTime() - start;
                    }

                    int nonEmptyVariants = 0;
                    for (ItemStack stack : variants) {
                        if (stack.isEmpty()) {
                            continue;
                        }

                        nonEmptyVariants++;
                        if (stacks.size() < nbtVariantCap) {
                            stacks.add(stack);
                        }
                    }

                    stats.variants += stacks.size();
                    if (nonEmptyVariants > nbtVariantCap) {
                        stats.cappedItems++;
                        AutoEMCFileLogger.warn("[AutoEMC] NBT-CAPPED item=" + itemId(item)
                                + " variants=" + nonEmptyVariants + " cap=" + nbtVariantCap);
                    }

                    if (!stacks.isEmpty()) {
                        return stacks;
                    }
                } catch (Throwable error) {
                    // Use default stack below.
                    AutoEMC.LOGGER.debug("AutoEMC: could not collect item variants for {} after {}.",
                            itemId(item), error.getClass().getSimpleName());
                    AutoEMCFileLogger.warn("Could not collect item variants for " + itemId(item)
                            + " after " + error.getClass().getSimpleName() + ".");
                }
            }
        }

        ItemStack stack = new ItemStack(item);
        if (!stack.isEmpty()) {
            stacks.add(stack);
        }
        return stacks;
    }

    private static final class NbtScanStats {
        private int items = 0;
        private int variants = 0;
        private int synthesized = 0;
        private int cappedItems = 0;
        private long collectionNanos = 0L;
    }

    private static String itemId(Item item) {
        ResourceLocation id = item.getRegistryName();
        return id == null ? item.getClass().getName() : id.toString();
    }

    private static String stackToNss(ItemStack stack) {
        ResourceLocation id = stack.getItem().getRegistryName();
        CompoundNBT tag = stack.getTag();

        if (id == null) {
            return "minecraft:air";
        }

        if (tag == null || tag.isEmpty()) {
            return id.toString();
        }

        CompoundNBT normalized = tag.copy();

        if (normalized.contains("Damage", 99) && normalized.getInt("Damage") == 0) {
            normalized.remove("Damage");
        }

        if (normalized.isEmpty()) {
            return id.toString();
        }

        return id.toString() + normalized.toString();
    }

    private static List<Item> collectItems(TreeSet<String> itemIds) {
        List<Item> items = new ArrayList<Item>();

        for (Item item : ForgeRegistries.ITEMS.getValues()) {
            if (item == Items.AIR) {
                continue;
            }

            ResourceLocation id = item.getRegistryName();
            if (id == null) {
                continue;
            }

            itemIds.add(id.toString());
            items.add(item);
        }

        return items;
    }

    private static String hashItemIds(TreeSet<String> itemIds) {
        StringBuilder builder = new StringBuilder();
        for (String id : itemIds) {
            builder.append(id).append('\n');
        }
        return Integer.toHexString(builder.toString().hashCode());
    }

    private static String buildSignature(TreeSet<String> itemIds) {
        StringBuilder builder = new StringBuilder();
        builder.append("solver=").append(SOLVER_VERSION).append('\n');

        for (String id : itemIds) {
            builder.append(id).append('\n');
        }

        AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
        appendSignatureList(builder, "projectEIntegrationBaselines", cfg.projectEIntegrationBaselines.get());
        appendSignatureList(builder, "tagFallbackMaterials", cfg.tagFallbackMaterials.get());
        appendSignatureList(builder, "tagFallbackForms", cfg.tagFallbackForms.get());
        appendSignatureList(builder, "tagFallbackNamespaces", cfg.tagFallbackNamespaces.get());
        appendSignatureList(builder, "oreVariantMultipliers", cfg.oreVariantMultipliers.get());
        appendSignatureList(builder, "protectedCheapFallbackPatterns", cfg.protectedCheapFallbackPatterns.get());
        appendSignatureList(builder, "nbtMaterialMultipliers", cfg.nbtMaterialMultipliers.get());

        builder.append("solveRecipes=").append(cfg.solveRecipes.get()).append('\n');
        builder.append("useMapperFramework=").append(cfg.useMapperFramework.get()).append('\n');
        builder.append("useBundledProjectEMappingConversions=")
                .append(cfg.useBundledProjectEMappingConversions.get()).append('\n');
        appendSignatureList(builder, "protectedNamespaces", cfg.protectedNamespaces.get());
        appendSignatureList(builder, "itemBlacklist", cfg.itemBlacklist.get());
        appendSignatureList(builder, "itemWhitelist", cfg.itemWhitelist.get());
        appendSignatureList(builder, "recipeBlacklist", cfg.recipeBlacklist.get());
        appendSignatureList(builder, "ignoredRecipePatterns", cfg.ignoredRecipePatterns.get());
        appendSignatureList(builder, "noEmcPatterns", cfg.noEmcPatterns.get());
        appendSignatureList(builder, "fixedEmcOverrides", cfg.fixedEmcOverrides.get());
        appendSignatureList(builder, "reusableCatalystPatterns", cfg.reusableCatalystPatterns.get());
        builder.append("maxGeneratedEmc=").append(cfg.maxGeneratedEmc.get()).append('\n');
        builder.append("treatDamageableIngredientsAsTools=").append(cfg.treatDamageableIngredientsAsTools.get()).append('\n');
        builder.append("readGenericMachineRecipes=").append(cfg.readGenericMachineRecipes.get()).append('\n');
        builder.append("useFallback=").append(cfg.useFallbackForUnsolvable.get()).append('\n');
        builder.append("useProjectEIntegrationBaselines=").append(cfg.useProjectEIntegrationBaselines.get()).append('\n');
        builder.append("useForgeTagFallback=").append(cfg.useForgeTagFallback.get()).append('\n');
        builder.append("giveCreativeNoRecipeItemsOneEmc=").append(cfg.giveCreativeNoRecipeItemsOneEmc.get()).append('\n');
        builder.append("scanNbtVariants=").append(cfg.scanNbtVariants.get()).append('\n');
        builder.append("runNbtPassAfterBasicPass=").append(cfg.runNbtPassAfterBasicPass.get()).append('\n');
        builder.append("maxNbtVariantsPerItem=").append(cfg.maxNbtVariantsPerItem.get()).append('\n');
        builder.append("useNbtMaterialResolvers=").append(cfg.useNbtMaterialResolvers.get()).append('\n');
        builder.append("useLiveNbtMaterialResolution=").append(cfg.useLiveNbtMaterialResolution.get()).append('\n');
        builder.append("liveNbtResolverSeedValue=").append(cfg.liveNbtResolverSeedValue.get()).append('\n');
        builder.append("minimumUsableRecipes=").append(cfg.minimumUsableRecipesBeforeFallback.get()).append('\n');

        builder.append("commonBase=").append(cfg.commonBase.get()).append('\n');
        builder.append("uncommonBase=").append(cfg.uncommonBase.get()).append('\n');
        builder.append("rareBase=").append(cfg.rareBase.get()).append('\n');
        builder.append("epicBase=").append(cfg.epicBase.get()).append('\n');
        builder.append("unstackable=").append(cfg.unstackableMultiplier.get()).append('\n');
        builder.append("lowStack=").append(cfg.lowStackMultiplier.get()).append('\n');
        builder.append("lowThreshold=").append(cfg.lowStackThreshold.get()).append('\n');
        builder.append("durability=").append(cfg.durabilityPerPoint.get()).append('\n');
        builder.append("minimumEmc=").append(cfg.minimumEmc.get()).append('\n');

        return Integer.toHexString(builder.toString().hashCode());
    }

    private static void appendSignatureList(StringBuilder builder, String name,
                                            List<? extends String> values) {
        builder.append(name).append('=');
        for (String value : values) {
            if (value != null) {
                builder.append(value.trim().toLowerCase(Locale.ROOT)).append(',');
            }
        }
        builder.append('\n');
    }


    private static Map<String, Long> readAutoGeneratedValues() {
        Map<String, Long> result = new HashMap<String, Long>();
        for (Map.Entry<String, Long> entry : CustomEmcFileWriter.readGeneratedValues().entrySet()) {
            result.put(normalizeGeneratedId(entry.getKey()), entry.getValue());
        }
        return result;
    }

    private static boolean isAutoGeneratedId(String itemId, Map<String, Long> autoGeneratedValues) {
        return itemId != null && autoGeneratedValues.containsKey(normalizeGeneratedId(itemId));
    }

    private static Long autoGeneratedValue(String itemId, Map<String, Long> autoGeneratedValues) {
        return itemId == null ? null : autoGeneratedValues.get(normalizeGeneratedId(itemId));
    }

    /**
     * Default damage is not a meaningful item variant. It must match the bare
     * recipe output id so armor/tools can be recalculated and rewritten.
     */
    private static String normalizeGeneratedId(String itemId) {
        if (itemId != null && itemId.endsWith("{Damage:0}")) {
            return itemId.substring(0, itemId.length() - "{Damage:0}".length());
        }
        return itemId;
    }

    private static SolveState readState() {
        if (!Files.exists(STATE_FILE)) {
            return new SolveState();
        }

        try (Reader reader = Files.newBufferedReader(STATE_FILE)) {
            SolveState state = GSON.fromJson(reader, SolveState.class);
            return state == null ? new SolveState() : state;
        } catch (IOException error) {
            AutoEMC.LOGGER.warn("AutoEMC: unable to read recipe_solve_state.json.", error);
            return new SolveState();
        }
    }

    private static void writeState(SolveState state) {
        try {
            Files.createDirectories(STATE_FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(STATE_FILE)) {
                GSON.toJson(state, writer);
            }
        } catch (IOException error) {
            AutoEMC.LOGGER.warn("AutoEMC: unable to write recipe_solve_state.json.", error);
        }
    }

    private static final class SolveState {
        private String registryHash = "";
        private String scanSignature = "";
        private int solverVersion = 0;
        private boolean completed = false;
        private int knownProjectEValues = 0;
        private int missingNormalItems = 0;
        private int recipeCount = 0;
        private int recipeSolvedEntries = 0;
        private int unresolvedNormalItems = 0;
        private int writtenEntries = 0;
        private boolean followUpPending = false;
    }

    private static final class BaselineRules {
        private final boolean enabled;
        private final Map<String, Long> itemValues;
        private final Map<ResourceLocation, Long> tagValues;

        private BaselineRules() {
            AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
            enabled = cfg.useProjectEIntegrationBaselines.get();
            itemValues = new HashMap<String, Long>();
            tagValues = new HashMap<ResourceLocation, Long>();
            loadBundledBaseline("assets/autoemc/baselines/projecte_1_20_1_pregenerated.json");
            loadBundledBaseline("assets/autoemc/baselines/projecte_integration_defaults_all_versions.json");
            parseAssignments(cfg.projectEIntegrationBaselines.get());
        }

        private static BaselineRules fromConfig() {
            return new BaselineRules();
        }

        private Long valueFor(ItemStack stack) {
            if (!enabled || stack == null || stack.isEmpty()) {
                return null;
            }

            ResourceLocation id = stack.getItem().getRegistryName();
            if (id != null) {
                Long exactNbt = itemValues.get(stackToNss(stack).toLowerCase(Locale.ROOT));
                if (exactNbt != null) {
                    return exactNbt;
                }

                Long exact = itemValues.get(id.toString().toLowerCase(Locale.ROOT));
                if (exact != null) {
                    return exact;
                }
            }

            Long best = null;
            int bestDepth = -1;
            boolean pamCropsLoaded = net.minecraftforge.fml.ModList.get().isLoaded("pamhc2crops");
            for (ResourceLocation tag : stack.getItem().getTags()) {
                Long value = tagValues.get(tag);
                if (value == null || com.dklyntly.autoemc.core.BaselinePrecedence.pamOnlyTag(tag.getNamespace(), tag.getPath(), pamCropsLoaded)) continue;
                int depth = com.dklyntly.autoemc.core.BaselinePrecedence.depth(tag.getPath());
                if (com.dklyntly.autoemc.core.BaselinePrecedence.replaces(best, bestDepth, value.longValue(), depth)) {
                    best = value;
                    bestDepth = depth;
                }
            }
            return best;
        }

        private void parseAssignments(List<? extends String> entries) {
            for (String entry : entries) {
                int separator = entry == null ? -1 : entry.indexOf('=');
                if (separator <= 0 || separator >= entry.length() - 1) {
                    continue;
                }

                String target = entry.substring(0, separator).trim().toLowerCase(Locale.ROOT);
                long value;
                try {
                    value = Long.parseLong(entry.substring(separator + 1).trim());
                } catch (NumberFormatException ignored) {
                    AutoEMC.LOGGER.warn("AutoEMC: ignored invalid ProjectE Integration baseline '{}'.", entry);
                    continue;
                }

                if (target.startsWith("#")) {
                    ResourceLocation tag = ResourceLocation.tryParse(target.substring(1));
                    if (tag != null) {
                        tagValues.put(tag, value);
                    }
                } else {
                    itemValues.put(target, value);
                }
            }
        }

        private void loadBundledBaseline(String resourcePath) {
            InputStream stream = EMCAutoFiller.class.getClassLoader().getResourceAsStream(resourcePath);
            if (stream == null) {
                AutoEMC.LOGGER.warn("AutoEMC: bundled baseline '{}' was not found.", resourcePath);
                return;
            }

            try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                JsonObject root = GSON.fromJson(reader, JsonObject.class);
                if (root == null) {
                    return;
                }

                int loaded = 0;
                for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                    String target = entry.getKey() == null ? "" : entry.getKey().trim().toLowerCase(Locale.ROOT);
                    JsonElement valueElement = entry.getValue();
                    if (target.isEmpty() || valueElement == null || !valueElement.isJsonPrimitive()) {
                        continue;
                    }

                    try {
                        long value = valueElement.getAsLong();
                        if (value > 0) {
                            if (target.startsWith("#")) {
                                ResourceLocation tag = ResourceLocation.tryParse(target.substring(1));
                                if (tag != null) {
                                    Long existing = tagValues.get(tag);
                                    if (existing == null || value > existing.longValue()) {
                                        tagValues.put(tag, value);
                                    }
                                }
                            } else {
                                Long existing = itemValues.get(target);
                                if (existing == null || value > existing.longValue()) {
                                    itemValues.put(target, value);
                                }
                            }
                            loaded++;
                        }
                    } catch (NumberFormatException ignored) {
                        AutoEMC.LOGGER.warn("AutoEMC: ignored invalid bundled baseline value for '{}'.", target);
                    }
                }

                AutoEMCFileLogger.info("[AutoEMC] Loaded " + loaded
                        + " bundled ProjectE baseline value(s) from " + resourcePath + ".");
            } catch (IOException error) {
                AutoEMC.LOGGER.warn("AutoEMC: could not read bundled baseline '{}'.", resourcePath, error);
                AutoEMCFileLogger.warn("Could not read bundled ProjectE baseline " + resourcePath
                        + " after " + error.getClass().getSimpleName() + ".");
            }
        }
    }

    private static final class TagFallbackRules {
        private static final Map<String, String> ID_FORM_SUFFIXES = buildIdFormSuffixes();
        private static final Map<String, String> ID_FORM_PREFIXES = buildIdFormPrefixes();

        private final boolean enabled;
        private final Map<String, Long> materialValues;
        private final Map<String, Double> formMultipliers;
        private final Map<String, Double> oreVariantMultipliers;
        private final Set<String> tagNamespaces;

        private TagFallbackRules() {
            AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
            enabled = cfg.useForgeTagFallback.get();
            materialValues = parseLongMap(cfg.tagFallbackMaterials.get());
            formMultipliers = parseDoubleMap(cfg.tagFallbackForms.get());
            oreVariantMultipliers = parseDoubleMap(cfg.oreVariantMultipliers.get());
            tagNamespaces = parseStringSet(cfg.tagFallbackNamespaces.get());
        }

        private static TagFallbackRules fromConfig() {
            return new TagFallbackRules();
        }

        private Long valueFor(ItemStack stack) {
            if (!enabled || stack == null || stack.isEmpty()) {
                return null;
            }

            Long best = null;
            for (ResourceLocation tag : stack.getItem().getTags()) {
                Long value = valueForTag(tag);
                if (value != null && (best == null || value.longValue() > best.longValue())) {
                    best = value;
                }
            }

            ResourceLocation id = stack.getItem().getRegistryName();
            Long itemValue = valueForItemId(id);
            if (itemValue != null && (best == null || itemValue.longValue() > best.longValue())) {
                best = itemValue;
            }
            return best;
        }

        private Long valueForTag(ResourceLocation tag) {
            if (tag == null || !tagNamespaces.contains(tag.getNamespace())) {
                return null;
            }

            String path = tag.getPath().toLowerCase(Locale.ROOT);
            int slash = path.indexOf('/');
            if (slash <= 0 || slash >= path.length() - 1) {
                return null;
            }

            String form = path.substring(0, slash);
            String material = normalizeMaterialName(path.substring(slash + 1));
            Double multiplier = formMultipliers.get(form);
            Long base = materialValues.get(material);

            if (multiplier == null || base == null) {
                return null;
            }

            return Math.max(1L, Math.round(base.longValue() * multiplier.doubleValue()));
        }

        private Long materialValue(String material) {
            if (material == null) {
                return null;
            }
            return materialValues.get(normalizeMaterialName(material));
        }

        private Long valueForItemId(ResourceLocation id) {
            if (id == null) {
                return null;
            }

            String path = id.getPath().toLowerCase(Locale.ROOT);
            for (Map.Entry<String, String> entry : ID_FORM_SUFFIXES.entrySet()) {
                String suffix = entry.getKey();
                if (!path.endsWith(suffix)) {
                    continue;
                }

                Long value = valueForItemIdForm(path, suffix, "", entry.getValue());
                if (value != null) {
                    return value;
                }
            }

            for (Map.Entry<String, String> entry : ID_FORM_PREFIXES.entrySet()) {
                String prefix = entry.getKey();
                if (!path.startsWith(prefix)) {
                    continue;
                }

                Long value = valueForItemIdForm(path, "", prefix, entry.getValue());
                if (value != null) {
                    return value;
                }
            }

            return null;
        }

        private Long valueForItemIdForm(String path, String suffix, String prefix, String form) {
            Double formMultiplier = formMultipliers.get(form);
            if (formMultiplier == null) {
                return null;
            }

            String material = materialFromPath(path, suffix, prefix);
            Long base = materialValues.get(material);
            if (base == null) {
                return null;
            }

            double multiplier = formMultiplier.doubleValue();
            if ("ores".equals(form) || "raw_ores".equals(form)) {
                for (Map.Entry<String, Double> entry : oreVariantMultipliers.entrySet()) {
                    if (path.contains(entry.getKey())) {
                        multiplier *= entry.getValue().doubleValue();
                    }
                }
            }

            return Math.max(1L, Math.round(base.longValue() * multiplier));
        }

        private String materialFromPath(String path, String suffix, String prefix) {
            String value = path;
            if (!prefix.isEmpty() && value.startsWith(prefix)) {
                value = value.substring(prefix.length());
            }
            if (!suffix.isEmpty() && value.endsWith(suffix)) {
                value = value.substring(0, value.length() - suffix.length());
            }

            boolean changed = true;
            while (changed) {
                changed = false;
                for (String variantPrefix : oreVariantMultipliers.keySet()) {
                    if (!variantPrefix.isEmpty() && value.startsWith(variantPrefix)) {
                        value = value.substring(variantPrefix.length());
                        changed = true;
                    }
                }
            }

            String best = normalizeMaterialName(value);
            for (String material : materialValues.keySet()) {
                if (value.equals(material) || value.endsWith("_" + material)) {
                    if (material.length() > best.length()) {
                        best = material;
                    }
                }
            }
            return best;
        }

        private static Map<String, String> buildIdFormSuffixes() {
            Map<String, String> map = new LinkedHashMap<String, String>();
            map.put("_raw_ore", "raw_ores");
            map.put("_raw_block", "raw_storage_blocks");
            map.put("_dirty_dust", "dusts");
            map.put("_ore", "ores");
            map.put("_ingot", "ingots");
            map.put("_nugget", "nuggets");
            map.put("_dust", "dusts");
            map.put("_gem", "gems");
            map.put("_block", "storage_blocks");
            map.put("_plate", "plates");
            map.put("_gear", "gears");
            map.put("_rod", "rods");
            map.put("_wire", "wires");
            map.put("_crystal", "crystals");
            map.put("_shard", "shards");
            map.put("_clump", "clumps");
            map.put("_cluster", "clusters");
            map.put("_chunk", "chunks");
            map.put("_coin", "coins");
            return map;
        }

        private static Map<String, String> buildIdFormPrefixes() {
            Map<String, String> map = new LinkedHashMap<String, String>();
            map.put("raw_ore_", "raw_ores");
            map.put("raw_block_", "raw_storage_blocks");
            map.put("raw_", "raw_materials");
            map.put("ingot_", "ingots");
            map.put("nugget_", "nuggets");
            map.put("dust_", "dusts");
            map.put("dirty_dust_", "dusts");
            map.put("gem_", "gems");
            map.put("block_", "storage_blocks");
            map.put("plate_", "plates");
            map.put("gear_", "gears");
            map.put("rod_", "rods");
            map.put("wire_", "wires");
            map.put("crystal_", "crystals");
            map.put("shard_", "shards");
            map.put("clump_", "clumps");
            map.put("cluster_", "clusters");
            map.put("chunk_", "chunks");
            map.put("coin_", "coins");
            return map;
        }

        private static String normalizeMaterialName(String raw) {
            String value = raw == null ? "" : raw.toLowerCase(Locale.ROOT).trim();
            if (value.startsWith("raw_")) {
                value = value.substring("raw_".length());
            }
            return value;
        }

        private static Map<String, Long> parseLongMap(List<? extends String> entries) {
            Map<String, Long> result = new HashMap<String, Long>();
            for (String entry : entries) {
                int separator = entry == null ? -1 : entry.indexOf('=');
                if (separator <= 0 || separator >= entry.length() - 1) {
                    continue;
                }

                String key = entry.substring(0, separator).trim().toLowerCase(Locale.ROOT);
                try {
                    result.put(key, Long.valueOf(entry.substring(separator + 1).trim()));
                } catch (NumberFormatException ignored) {
                    AutoEMC.LOGGER.warn("AutoEMC: ignored invalid tag fallback material entry '{}'.", entry);
                }
            }
            return result;
        }

        private static Map<String, Double> parseDoubleMap(List<? extends String> entries) {
            Map<String, Double> result = new HashMap<String, Double>();
            for (String entry : entries) {
                int separator = entry == null ? -1 : entry.indexOf('=');
                if (separator <= 0 || separator >= entry.length() - 1) {
                    continue;
                }

                String key = entry.substring(0, separator).trim().toLowerCase(Locale.ROOT);
                try {
                    result.put(key, Double.valueOf(entry.substring(separator + 1).trim()));
                } catch (NumberFormatException ignored) {
                    AutoEMC.LOGGER.warn("AutoEMC: ignored invalid tag fallback form entry '{}'.", entry);
                }
            }
            return result;
        }

        private static Set<String> parseStringSet(List<? extends String> entries) {
            Set<String> result = new HashSet<String>();
            for (String entry : entries) {
                if (entry == null) {
                    continue;
                }

                String value = entry.trim().toLowerCase(Locale.ROOT);
                if (!value.isEmpty()) {
                    result.add(value);
                }
            }
            return result;
        }
    }

}
