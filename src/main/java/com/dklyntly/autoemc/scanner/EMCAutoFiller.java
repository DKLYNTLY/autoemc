package com.dklyntly.autoemc.scanner;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.dklyntly.autoemc.core.CoreRecipe;
import com.dklyntly.autoemc.core.EmcSolver;
import com.dklyntly.autoemc.logging.AutoEMCFileLogger;
import com.dklyntly.autoemc.mapper.EmcConversion;
import com.dklyntly.autoemc.mapper.EmcMapperRegistry;
import com.dklyntly.autoemc.nbt.NbtMaterialEmcCalculator;
import com.dklyntly.autoemc.nbt.NbtMaterialResolution;
import com.dklyntly.autoemc.nbt.NbtMaterialResolverRegistry;
import com.dklyntly.autoemc.ownership.EmcOwnershipArbiter;
import com.dklyntly.autoemc.storage.CustomEmcFileWriter;
import com.dklyntly.autoemc.storage.CustomEmcJsonEntry;
import com.dklyntly.autoemc.storage.ItemRegistryTracker;
import com.dklyntly.autoemc.solver.NetEmcCalculator;
import com.dklyntly.autoemc.solver.WeightedEmcCalculator;
import com.dklyntly.autoemc.solver.RationalEmc;
import com.dklyntly.autoemc.integration.IntegrationBridge;
import com.dklyntly.autoemc.integration.NormalizedKeys;
import com.dklyntly.autoemc.integration.GeneratedEmcIsolation;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.nss.NSSItem;
import moze_intel.projecte.api.proxy.IEMCProxy;
import moze_intel.projecte.api.event.EMCRemapEvent;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import net.minecraft.world.item.crafting.SmithingTrimRecipe;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeSet;

/**
 * AutoEMC recipe engine.
 *
 * Pipeline (AutoEMC 3):
 *  1. Keep every ProjectE, manual and pack value; never price protected
 *     namespaces (minecraft, projecte), blacklisted or non-whitelisted items.
 *  2. Read every loaded recipe. Tools, amulets and other items left in the
 *     grid are catalysts and cost nothing; returned containers are refunded.
 *  3. Give raw materials an estimate (baselines, tag materials, rarity).
 *  4. Solve everything at once with the cheapest-path solver (core.EmcSolver):
 *     loops cannot inflate values, and exact recipe chains always beat
 *     estimates.
 *  5. Write only AutoEMC-owned entries; entries a person edited are never
 *     touched, and stale AutoEMC entries are removed.
 */
public class EMCAutoFiller {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final int SOLVER_VERSION = 100;
    private static final int RELOAD_DELAY_TICKS = 20;
    private static final int PROJECTE_READY_RETRY_TICKS = 20;
    private static final int PROJECTE_READY_TIMEOUT_TICKS = 20 * 60;
    private static final Map<String, List<String>> MAPPER_TAG_OPTIONS_CACHE =
            new HashMap<String, List<String>>();
    private static final Path STATE_FILE =
            FMLPaths.CONFIGDIR.get().resolve("autoemc").resolve("recipe_solve_state.json");

    private static MinecraftServer server;
    private static ScanJob job;
    private static int reloadCountdown = -1;
    private static int startupScanCountdown = -1;
    private static int startupScanWaitedTicks = 0;
    private static String lastStatus = "[AutoEMC] Waiting for server start.";
    private static final Map<String, String> LAST_PROVENANCE = new HashMap<String, String>();
    private static int lastSuspiciousCount = 0;

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        server = event.getServer();
        AutoEMCFileLogger.startSession("Server started — solver version " + SOLVER_VERSION);

        startupScanWaitedTicks = 0;
        startupScanCountdown = PROJECTE_READY_RETRY_TICKS;
        announce("Waiting for ProjectE to finish loading its EMC mappings.");
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        server = null; job = null; startupScanCountdown = -1; reloadCountdown = -1;
        MAPPER_TAG_OPTIONS_CACHE.clear(); LAST_PROVENANCE.clear();
        GeneratedEmcIsolation.clear();
    }

    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() != null || server == null) return;
        job = null; MAPPER_TAG_OPTIONS_CACHE.clear();
        startupScanWaitedTicks = 0; startupScanCountdown = PROJECTE_READY_RETRY_TICKS;
    }

    @SubscribeEvent
    public static void onEmcRemap(EMCRemapEvent event) {
        if (server == null) return;
        job = null; MAPPER_TAG_OPTIONS_CACHE.clear();
        startupScanWaitedTicks = 0; startupScanCountdown = PROJECTE_READY_RETRY_TICKS;
    }

    private static void startScan(boolean force, String forcedReason) {
        try {
            prepareScan(force, forcedReason);
        } catch (RuntimeException | LinkageError error) {
            job = null;
            AutoEMC.LOGGER.error("AutoEMC: scan preparation failed; EMC files were not written", error);
            warn("Scan aborted before writing: " + error.getMessage());
        }
    }

    private static void prepareScan(boolean force, String forcedReason) {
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

        Object proxy = ProjectECompat.getEMCProxy();
        if (proxy == null) {
            warn("Skipped: ProjectE's EMC proxy is unavailable.");
            return;
        }

        if (!ProjectECompat.isMappingReady(proxy)) {
            warn("Skipped: ProjectE mapping is not ready. No EMC files were changed.");
            return;
        }

        TreeSet<String> itemIds = new TreeSet<String>();
        List<Item> items = collectItems(itemIds);
        String registryHash = hashItemIds(itemIds);
        IntegrationBridge.Batch prepared = IntegrationBridge.collect(server);
        String signature = ScanFingerprint.of(server, SOLVER_VERSION, prepared);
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

        job = new ScanJob(proxy, items, itemIds, registryHash, signature);
        job.integration = prepared;
        lastSuspiciousCount = 0;
        announce("Starting AutoEMC scan — " + reason + ". "
                        + "Step 1 of 5: checking existing ProjectE EMC for " + items.size() + " items.",
                "Starting a scan (" + reason + ") — checking " + items.size() + " items...");
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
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
                        .then(Commands.argument("item", StringArgumentType.word())
                                .executes(context -> {
                                    String item = StringArgumentType.getString(context, "item").toLowerCase(Locale.ROOT);
                                    String explanation = explain(item);
                                    context.getSource().sendSuccess(() -> Component.literal(explanation == null
                                            ? "[AutoEMC] No calculation provenance is available for " + item + ". Run a rescan first."
                                            : "[AutoEMC] " + item + ": " + explanation), false);
                                    return explanation == null ? 0 : 1;
                                })))
                .then(Commands.literal("audit")
                        .executes(context -> {
                            context.getSource().sendSuccess(() -> Component.literal(
                                    "[AutoEMC] Last scan recorded " + lastSuspiciousCount
                                            + " suspicious or deliberately unpriced item(s). See autoemc-debug.log."), false);
                            return lastSuspiciousCount;
                        }))
                .then(Commands.literal("clear")
                        .executes(context -> {
                            if (job != null) {
                                context.getSource().sendFailure(Component.literal("[AutoEMC] A scan is running; try again when it finishes."));
                                return 0;
                            }
                            int removed = CustomEmcFileWriter.mergeAndWrite(new ArrayList<CustomEmcJsonEntry>(), new HashMap<String, Long>());
                            writeState(new SolveState());
                            context.getSource().sendSuccess(() -> Component.literal("[AutoEMC] Removed " + removed
                                    + " AutoEMC entries from custom_emc.json. Manual values were kept. Restart to apply;"
                                    + " AutoEMC will scan again on the next start."), true);
                            return removed;
                        })));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (startupScanCountdown >= 0 && job == null) {
            if (startupScanCountdown == 0) {
                Object proxy = ProjectECompat.getEMCProxy();
                if (proxy != null && ProjectECompat.isMappingReady(proxy)) {
                    startupScanCountdown = -1;
                    startScan(false, null);
                } else {
                    startupScanWaitedTicks += PROJECTE_READY_RETRY_TICKS;
                    if (startupScanWaitedTicks >= PROJECTE_READY_TIMEOUT_TICKS) {
                        startupScanCountdown = -1;
                        warn("Skipped: ProjectE's EMC mappings never became ready. "
                                + "No EMC files were changed; check the ProjectE startup log.");
                    } else {
                        startupScanCountdown = PROJECTE_READY_RETRY_TICKS;
                    }
                }
            } else {
                startupScanCountdown--;
            }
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
                    server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "reload");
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

        if (event.getEntity() instanceof ServerPlayer) {
            ((ServerPlayer) event.getEntity()).sendSystemMessage(formatChatMessage(lastStatus));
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

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.sendSystemMessage(formatChatMessage(message));
        }
    }

    private static Component formatChatMessage(String fullMessage) {
        String prefix = "[AutoEMC] ";
        String body = fullMessage != null && fullMessage.startsWith(prefix)
                ? fullMessage.substring(prefix.length())
                : String.valueOf(fullMessage);

        ChatTone tone = ChatTone.forMessage(body);
        String cleanedBody = tone.removeStepPrefix(body);

        Component root = Component.literal("[AutoEMC]")
                .withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.BOLD);

        Component label = Component.literal(" " + tone.label + " ")
                .withStyle(tone.labelColor, ChatFormatting.BOLD);
        root = root.copy().append(label);

        Component marker = Component.literal(tone.marker + " ")
                .withStyle(tone.labelColor, ChatFormatting.BOLD);
        root = root.copy().append(marker);

        Component detail = Component.literal(cleanedBody)
                .withStyle(tone.messageColor);
        root = root.copy().append(detail);

        return root;
    }

    /**
     * A compact state badge gives the player the important information first.
     * Each of the six phases has a stable color, so it is easy to follow a
     * long scan without reading every word.
     */
    private enum ChatTone {
        START("START", "▶", ChatFormatting.GOLD, ChatFormatting.YELLOW, false),
        STEP_1("1/5 CHECK", "»", ChatFormatting.AQUA, ChatFormatting.WHITE, true),
        STEP_2("2/5 RECIPES", "»", ChatFormatting.GOLD, ChatFormatting.WHITE, true),
        STEP_3("3/5 ESTIMATES", "»", ChatFormatting.GREEN, ChatFormatting.WHITE, true),
        STEP_4("4/5 SOLVE", "»", ChatFormatting.LIGHT_PURPLE, ChatFormatting.WHITE, true),
        STEP_5("5/5 SAVE", "»", ChatFormatting.YELLOW, ChatFormatting.WHITE, true),
        DONE("DONE", "✓", ChatFormatting.GREEN, ChatFormatting.GREEN, false),
        RELOAD("RELOAD", "↻", ChatFormatting.LIGHT_PURPLE, ChatFormatting.LIGHT_PURPLE, false),
        WARNING("WARN", "!", ChatFormatting.YELLOW, ChatFormatting.YELLOW, false),
        ERROR("ERROR", "×", ChatFormatting.RED, ChatFormatting.RED, false),
        SKIPPED("SKIP", "—", ChatFormatting.DARK_GRAY, ChatFormatting.GRAY, false),
        INFO("INFO", "•", ChatFormatting.GRAY, ChatFormatting.WHITE, true);

        private final String label;
        private final String marker;
        private final ChatFormatting labelColor;
        private final ChatFormatting messageColor;
        private final boolean isStageSummary;

        ChatTone(String label, String marker, ChatFormatting labelColor,
                 ChatFormatting messageColor, boolean isStageSummary) {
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

    private static final java.util.concurrent.ExecutorService SOLVER_THREAD =
            java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "AutoEMC solver");
                thread.setDaemon(true);
                return thread;
            });

    private static final class ScanJob {
        private final Object proxy;
        private final List<Item> items;
        private final TreeSet<String> itemIds;
        private final String registryHash;
        private final String signature;
        private final TierRules tiers;
        private final BaselineRules baselineRules;
        private final TagFallbackRules tagFallbackRules;
        private final ScanFilters filters;
        private final Map<String, Long> autoGeneratedValues;
        private final Map<String, Long> customAtStart = CustomEmcFileWriter.readCustomValues();
        private final Map<String, Long> protectedCustom = com.dklyntly.autoemc.integration.ProtectedCustomValues.expand(
                customAtStart, CustomEmcFileWriter.readGeneratedValues(), server.registryAccess());
        private IntegrationBridge.Batch integration;

        /** Values AutoEMC must respect: ProjectE, manual and pack values. Zero means "deliberately no EMC". */
        private final Map<String, Long> anchors = new HashMap<String, Long>();
        /** Items AutoEMC may price. */
        private final Set<String> missing = new HashSet<String>();
        private final Map<String, EmcSolver.Seed> seeds = new HashMap<String, EmcSolver.Seed>();
        private final Set<String> recipeOutputs = new HashSet<String>();
        private final List<CoreRecipe> recipes = new ArrayList<CoreRecipe>();

        // AutoEMC-generated entries only, separate from ProjectE-known values.
        private final Map<String, Long> generated = new HashMap<String, Long>();
        private final Map<String, String> provenance = new HashMap<String, String>();

        private java.util.concurrent.Future<EmcSolver.Result> solving;
        private Phase phase = Phase.PROJECTE_VALUES;
        private int itemIndex = 0;
        private int unresolved = 0;
        private int estimated = 0;
        private int lastProgressPercent = -1;
        private int currentBatchSize;

        private ScanJob(Object proxy, List<Item> items, TreeSet<String> itemIds,
                        String registryHash, String signature) {
            this.proxy = proxy;
            this.items = items;
            this.itemIds = itemIds;
            this.registryHash = registryHash;
            this.signature = signature;
            this.tiers = TierRules.fromConfig();
            this.baselineRules = BaselineRules.fromConfig();
            this.tagFallbackRules = TagFallbackRules.fromConfig();
            this.filters = ScanFilters.fromConfig();
            this.autoGeneratedValues = readAutoGeneratedValues();
            this.autoGeneratedValues.entrySet().removeIf(entry -> !java.util.Objects.equals(customAtStart.get(entry.getKey()), entry.getValue()));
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
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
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
            long liveValue = ProjectECompat.getValue(proxy, stack);
            Long customValue = protectedCustom.get(key);
            Long recorded = autoGeneratedValues.get(key);
            if (customValue != null) {
                // Manual custom_emc.json value (including an explicit 0): always respected, never rewritten.
                autoGeneratedValues.remove(key);
                anchors.put(key, customValue);
                provenance.put(key, "manual custom_emc.json value = " + customValue);
                return;
            }
            boolean ours = recorded != null && recorded.longValue() == liveValue && !GeneratedEmcIsolation.nativeValue(stack);
            if (liveValue > 0 && !ours) {
                autoGeneratedValues.remove(key);
                anchors.put(key, liveValue);
                return;
            }
            if (!filters.mayPrice(key, stack)) {
                // Protected namespace, blacklist, whitelist or noEmcPatterns. Any old AutoEMC entry is removed.
                autoGeneratedValues.remove(key);
                anchors.put(key, 0L);
                provenance.put(key, "not priced: " + filters.reason(key, stack));
                return;
            }
            Long fixedOverride = configuredLong(key, AutoEMCConfig.COMMON.fixedEmcOverrides.get());
            if (fixedOverride != null && fixedOverride.longValue() > 0L) {
                missing.add(key);
                seeds.put(key, new EmcSolver.Seed(TIER_EXACT, fixedOverride.doubleValue(), "fixedEmcOverrides", true));
                return;
            }
            missing.add(key);
        }

        private void tickLoadRecipes() {
            recipes.clear();
            if (AutoEMCConfig.COMMON.solveRecipes.get()) {
                Set<String> handled = integration == null ? Set.of() : integration.handledRecipes();
                recipes.addAll(readRecipes(server, handled, filters));
                if (integration != null) {
                    for (var node : integration.nodes().entrySet()) {
                        String key = node.getKey();
                        if (anchors.containsKey(key) || missing.contains(key)) continue;
                        Long custom = protectedCustom.get(key);
                        Long recorded = autoGeneratedValues.get(key);
                        if (custom != null) {
                            autoGeneratedValues.remove(key); anchors.put(key, custom); continue;
                        }
                        long live = node.getValue() instanceof NSSItem item && !item.representsTag()
                                ? IEMCProxy.INSTANCE.getValue(ItemInfo.fromNSS(item)) : 0L;
                        if (live > 0 && (!java.util.Objects.equals(recorded, live) || (node.getValue() instanceof NSSItem nativeItem
                                && !nativeItem.representsTag() && GeneratedEmcIsolation.nativeValue(ItemInfo.fromNSS(nativeItem))))) {
                            autoGeneratedValues.remove(key); anchors.put(key, live); continue;
                        }
                        if (!key.startsWith("@") && !filters.mayPrice(key, null)) {
                            autoGeneratedValues.remove(key); anchors.put(key, 0L); continue;
                        }
                        missing.add(key);
                    }
                    for (EmcConversion conversion : integration.conversions()) {
                        if (conversion.phase == EmcConversion.Phase.BEFORE) integrationSeed(conversion);
                        else if (conversion.phase != EmcConversion.Phase.AFTER) {
                            CoreRecipe data = mapperConversionToRecipe(conversion);
                            if (data != null) recipes.add(data);
                        }
                    }
                }
            }

            recipeOutputs.clear();
            int consumedTools = 0;
            for (CoreRecipe recipe : recipes) {
                registerRecipeKey(recipe.output);
                for (CoreRecipe.Slot slot : recipe.slots) {
                    if (slot.catalyst) consumedTools++;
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
                                + consumedTools + " tool/catalyst slots will not be charged.",
                        "Step 2/5 — Loaded " + recipes.size() + " recipes.");
            }

            itemIndex = 0;
            lastProgressPercent = -1;
            phase = Phase.ESTIMATES;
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
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                if (id == null) continue;
                String key = id.toString();
                if (!missing.contains(key) || seeds.containsKey(key)) continue;
                ItemStack stack = new ItemStack(item);
                if (stack.isEmpty()) continue;
                if (integration != null && integration.rejectedOutputs().contains(key) && !recipeOutputs.contains(key)) continue;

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
            int tier = tiers.getTier(key);
            if (tier > TierRules.NONE) {
                return new EmcSolver.Seed(source ? TIER_SOURCE_GUESS : TIER_CRAFTED_GUESS, tiers.minimum(tier),
                        "progression tier estimate", false);
            }
            return new EmcSolver.Seed(source ? TIER_SOURCE_GUESS : TIER_CRAFTED_GUESS, rarityEstimate(stack),
                    "rarity estimate", false);
        }

        private void startSolve() {
            Map<String, Long> anchorCopy = new HashMap<String, Long>(anchors);
            Map<String, EmcSolver.Seed> seedCopy = new HashMap<String, EmcSolver.Seed>(seeds);
            List<CoreRecipe> recipeCopy = new ArrayList<CoreRecipe>(recipes);
            Set<String> assignable = new HashSet<String>(missing);
            double cap = AutoEMCConfig.COMMON.maxGeneratedEmc.get();
            detail("Step 4/5 — Solving " + recipeCopy.size() + " recipes for " + assignable.size() + " items.");
            solving = SOLVER_THREAD.submit(() -> EmcSolver.solve(anchorCopy, seedCopy, recipeCopy,
                    key -> key.startsWith("@") || assignable.contains(key), cap));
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
                if (key.startsWith("@")) continue;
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
                lastSuspiciousCount++;
            }
            unresolved = 0;
            for (String key : missing) {
                if (!key.startsWith("@") && !generated.containsKey(key)) unresolved++;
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

        /** Optional: material-NBT variants (Avaritia singularities, Roost chickens) get their own entries. */
        private void tickNbtVariants() {
            int end = Math.min(items.size(), itemIndex + batchSize());
            while (itemIndex < end) {
                Item item = items.get(itemIndex++);
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                if (id == null) continue;
                String baseKey = id.toString();
                if (!missing.contains(baseKey) && !anchors.containsKey(baseKey)) continue;
                if (Long.valueOf(0L).equals(anchors.get(baseKey))) continue;
                for (ItemStack stack : collectStacks(item, true)) {
                    if (stack.isEmpty()) continue;
                    String entryId = stackToNss(stack);
                    if (entryId.equals(baseKey) || generated.containsKey(entryId)) continue;
                    if (integration != null && integration.rejectedOutputs().contains(entryId)) continue;
                    if (ProjectECompat.hasValue(proxy, stack) && !isAutoGeneratedId(entryId, autoGeneratedValues)) continue;
                    NbtMaterialResolution material = NbtMaterialResolverRegistry.resolve(stack, AutoEMCConfig.COMMON);
                    Long value = NbtMaterialEmcCalculator.valueFor(material, AutoEMCConfig.COMMON);
                    if (value == null || value <= 0L) continue;
                    generated.put(entryId, value);
                    provenance.put(entryId, "NBT material resolver = " + value);
                }
            }
            progress("Step 4/5 — Pricing NBT variants", itemIndex, items.size(), "items");
            if (itemIndex >= items.size()) phase = Phase.WRITE;
        }

        private void tickWrite() {
            if (!ProjectECompat.isMappingReady(proxy)) {
                throw new IllegalStateException("ProjectE mapping became unavailable before writing");
            }
            if (!signature.equals(buildSignature(itemIds))) {
                throw new IllegalStateException("Recipes, tags, configuration or external EMC changed during the scan; rescan required");
            }
            if (integration != null) {
                for (EmcConversion conversion : integration.conversions()) {
                    if (conversion.phase == EmcConversion.Phase.AFTER) integrationSeed(conversion);
                }
            }
            List<CustomEmcJsonEntry> output = new ArrayList<CustomEmcJsonEntry>();
            for (Map.Entry<String, Long> entry : generated.entrySet()) {
                if (entry.getValue() != null && entry.getValue() > 0) output.add(new CustomEmcJsonEntry(entry.getKey(), entry.getValue()));
            }

            // Every AutoEMC-owned entry that this scan did not produce again is removed.
            // That repairs values written by older versions (diamond = 8, cobblestone = 16385, ...).
            int changed = CustomEmcFileWriter.mergeAndWrite(output, new HashMap<String, Long>());
            if (integration != null) com.dklyntly.autoemc.integration.IntegrationCoverageReport.write(integration.coverage());

            SolveState state = new SolveState();
            state.registryHash = registryHash;
            state.scanSignature = signature;
            state.solverVersion = SOLVER_VERSION;
            state.completed = true;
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
                if (AutoEMCConfig.COMMON.reloadProjectEAfterWrite.get()) {
                    announce("Complete — wrote, updated or removed " + changed
                            + " AutoEMC entries. /reload runs in one second; restart is still preferred.");
                    reloadCountdown = RELOAD_DELAY_TICKS;
                } else {
                    announce("Complete — wrote, updated or removed " + changed
                            + " AutoEMC entries. Restart Minecraft/server to load them.");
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
            if (itemId.startsWith("@")) return;
            generated.put(itemId, value);

            if (AutoEMCConfig.COMMON.logAddedItems.get()) {
                AutoEMC.LOGGER.info("AutoEMC: {} -> {}", itemId, value);
            }
        }

        private void integrationSeed(EmcConversion conversion) {
            String key = conversion.output;
            if (!missing.contains(key)) return;
            long seedValue = conversion.fixedValue;
            if (!key.startsWith("@") && integration.nodes().get(key) instanceof NSSItem item && !item.representsTag()) {
                Long customized = baselineRules.customizedValueFor(ItemInfo.fromNSS(item).createStack());
                if (customized != null) seedValue = customized;
            }
            if (conversion.phase == EmcConversion.Phase.AFTER) {
                if (seedValue <= 0L) generated.remove(key);
                else setGenerated(key, seedValue);
                provenance.put(key, "ProjectE Integration 8.4.0 value (after mapping) = " + seedValue);
                return;
            }
            if (seedValue == 0L) {
                missing.remove(key); anchors.put(key, 0L); seeds.remove(key);
            } else if (!seeds.containsKey(key) || !seeds.get(key).fixed) {
                seeds.put(key, new EmcSolver.Seed(TIER_EXACT, seedValue, "ProjectE Integration 8.4.0 baseline", true));
            }
        }

        private void registerRecipeKey(String key) {
            if (anchors.containsKey(key) || missing.contains(key)) return;
            if (key.startsWith("@")) { missing.add(key); return; }
            try {
                var identity = com.dklyntly.autoemc.storage.EmcEntryKey.identity(key);
                Long custom = protectedCustom.get(key);
                Long recorded = autoGeneratedValues.get(key);
                var nss = NSSItem.CODEC.codec().parse(net.minecraft.resources.RegistryOps.create(
                        com.mojang.serialization.JsonOps.INSTANCE, server.registryAccess()), identity).getOrThrow();
                long live = IEMCProxy.INSTANCE.getValue(ItemInfo.fromNSS(nss));
                if (custom != null) {
                    autoGeneratedValues.remove(key); anchors.put(key, custom);
                } else if (live > 0 && (!java.util.Objects.equals(recorded, live) || GeneratedEmcIsolation.nativeValue(ItemInfo.fromNSS(nss)))) {
                    autoGeneratedValues.remove(key); anchors.put(key, live);
                } else if (!filters.mayPrice(key, null)) {
                    autoGeneratedValues.remove(key); anchors.put(key, 0L);
                } else missing.add(key);
            } catch (RuntimeException error) {
                // An entry ProjectE cannot represent can neither be priced nor be used as an input.
                anchors.put(key, 0L);
                AutoEMCFileLogger.warn("[AutoEMC] Skipped unrepresentable recipe entry " + key + ": " + error.getMessage());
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
    private static List<CoreRecipe> readRecipes(MinecraftServer server, Set<String> specialized, ScanFilters filters) {
        List<CoreRecipe> result = new ArrayList<CoreRecipe>();
        int generic = 0;
        int skipped = 0;

        try {
            for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
                String id = holder.id().toString();
                if (specialized.contains(id)) continue;
                String type = recipeTypeId(holder.value());
                if (filters.skipRecipe(id, type)) {
                    skipped++;
                    continue;
                }
                CoreRecipe data = toCoreRecipe(holder.id(), holder.value(), type);
                if (data == null && AutoEMCConfig.COMMON.readGenericMachineRecipes.get()) {
                    data = genericRecipe(holder, type);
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

    private static String recipeTypeId(Recipe<?> recipe) {
        try {
            ResourceLocation type = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
            return type == null ? "" : type.toString();
        } catch (RuntimeException error) {
            return "";
        }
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
        if (conversion == null || conversion.inputs == null || conversion.inputs.isEmpty()) return null;
        String id = conversion.mapperId + ":" + conversion.conversionId;
        if (conversion.normalized) {
            CoreRecipe recipe = new CoreRecipe(id, "mapper", conversion.output, Math.max(1, conversion.outputCount));
            recipe.fixed = conversion.phase == EmcConversion.Phase.FIXED_CONVERSION;
            Map<String, Integer> weighted = new java.util.TreeMap<String, Integer>();
            for (EmcConversion.Input input : conversion.inputs) weighted.merge(input.id, input.count, Math::addExact);
            for (Map.Entry<String, Integer> input : weighted.entrySet()) {
                if (input.getValue() > 0) recipe.addSlot().option(input.getKey(), input.getValue());
                else if (input.getValue() < 0) recipe.addCredit(input.getKey(), -input.getValue());
            }
            return recipe.slots.isEmpty() ? null : recipe;
        }
        if (!isKnownItemId(conversion.output)) return null;
        CoreRecipe recipe = new CoreRecipe(id, "mapper", conversion.output.toLowerCase(Locale.ROOT), Math.max(1, conversion.outputCount));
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
            return isKnownItemId(id) ? List.of(id.toLowerCase(Locale.ROOT)) : null;
        }
        if ("tag".equals(type)) {
            return tagOptions(id);
        }
        return null;
    }

    /** Items in an item tag. {@code forge:} and {@code c:} spellings are both tried. */
    private static List<String> tagOptions(String rawTag) {
        String key = rawTag.toLowerCase(Locale.ROOT);
        List<String> cached = MAPPER_TAG_OPTIONS_CACHE.get(key);
        if (cached != null) {
            return cached;
        }

        List<String> options = new ArrayList<String>();
        for (String candidate : com.dklyntly.autoemc.core.TagAliases.candidates(key, true)) {
            ResourceLocation tag = ResourceLocation.tryParse(candidate);
            if (tag == null) continue;
            BuiltInRegistries.ITEM.getTag(TagKey.create(net.minecraft.core.registries.Registries.ITEM, tag)).ifPresent(set -> {
                for (var holder : set) {
                    ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(holder.value());
                    if (itemId != null && !options.contains(itemId.toString())) options.add(itemId.toString());
                }
            });
            if (!options.isEmpty()) break;
        }

        MAPPER_TAG_OPTIONS_CACHE.put(key, options);
        return options;
    }

    private static boolean isKnownItemId(String rawId) {
        ResourceLocation id = ResourceLocation.tryParse(rawId);
        return id != null && BuiltInRegistries.ITEM.containsKey(id);
    }

    private static CoreRecipe toCoreRecipe(ResourceLocation recipeId, Recipe<?> recipe, String type) {
        try {
            if (recipe.isSpecial() || recipe instanceof SmithingTrimRecipe) {
                return null;
            }

            ItemStack result = recipe.getResultItem(server.registryAccess());
            if (result.isEmpty() || BuiltInRegistries.ITEM.getKey(result.getItem()) == null) {
                return null;
            }

            List<Ingredient> rawIngredients;
            if (recipe instanceof SmithingTransformRecipe) {
                rawIngredients = getSmithingIngredients((SmithingRecipe) recipe);
                if (rawIngredients == null) {
                    return null;
                }
            } else {
                rawIngredients = new ArrayList<Ingredient>(recipe.getIngredients());
            }

            Map<Integer, ItemStack> remainders = craftingRemainders(recipe, rawIngredients);
            boolean crafting = recipe instanceof CraftingRecipe;
            boolean outputIsTool = result.isDamageableItem();
            String outputKey = stackToNss(result);
            CoreRecipe data = new CoreRecipe(recipeId(recipeId, recipe), type, outputKey, Math.max(1, result.getCount()));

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
            if (recipe instanceof SmithingTransformRecipe) {
                AutoEMCFileLogger.smithingRecipe(data.output, data.toString());
            }
            return data;
        } catch (Throwable error) {
            // A bad custom recipe must not stop all other recipes.
            AutoEMC.LOGGER.debug("AutoEMC: skipped recipe {} after {}.",
                    recipeId(recipeId, recipe), error.getClass().getSimpleName());
            AutoEMCFileLogger.warn("Skipped recipe " + recipeId(recipeId, recipe)
                    + " after " + error.getClass().getSimpleName() + ".");
            return null;
        }
    }

    /**
     * Asks a crafting recipe what it leaves in the grid. Mods that keep a tool,
     * knife, hammer or amulet in the grid report it here even when the item
     * itself has no crafting remainder (GitHub #2, #5).
     */
    private static Map<Integer, ItemStack> craftingRemainders(Recipe<?> recipe, List<Ingredient> ingredients) {
        Map<Integer, ItemStack> result = new HashMap<Integer, ItemStack>();
        if (!(recipe instanceof CraftingRecipe crafting) || ingredients.isEmpty() || ingredients.size() > 9) return result;
        try {
            int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : Math.min(3, ingredients.size());
            int height = recipe instanceof ShapedRecipe shaped ? shaped.getHeight() : (ingredients.size() + width - 1) / width;
            List<ItemStack> grid = new ArrayList<ItemStack>();
            for (int i = 0; i < width * height; i++) {
                Ingredient ingredient = i < ingredients.size() ? ingredients.get(i) : Ingredient.EMPTY;
                ItemStack[] stacks = ingredient == null ? new ItemStack[0] : ingredient.getItems();
                grid.add(stacks.length == 0 ? ItemStack.EMPTY : stacks[0].copyWithCount(1));
            }
            var remaining = crafting.getRemainingItems(net.minecraft.world.item.crafting.CraftingInput.of(width, height, grid));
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
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id == null) {
                continue;
            }
            any = true;
            String option = stackToNss(stack);
            double amount = Math.max(1, Math.min(64, stack.getCount()));

            ItemStack remainder = stack.hasCraftingRemainingItem() ? stack.getCraftingRemainingItem() : ItemStack.EMPTY;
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
            } else if (remainder != null && !remainder.isEmpty() && BuiltInRegistries.ITEM.getKey(remainder.getItem()) != null) {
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

    /** Reads a machine recipe that hides its inputs from Recipe#getIngredients through its JSON form. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static CoreRecipe genericRecipe(RecipeHolder<?> holder, String type) {
        try {
            Recipe recipe = holder.value();
            var codec = recipe.getSerializer().codec().codec();
            var encoded = codec.encodeStart(net.minecraft.resources.RegistryOps.create(com.mojang.serialization.JsonOps.INSTANCE,
                    server.registryAccess()), recipe);
            var json = (com.google.gson.JsonElement) encoded.result().orElse(null);
            if (json == null || !json.isJsonObject()) return null;
            return fromParsedJson(holder.id().toString(), type,
                    com.dklyntly.autoemc.core.JsonRecipeReader.read(json.getAsJsonObject()));
        } catch (Throwable error) {
            return null;
        }
    }

    private static CoreRecipe fromParsedJson(String id, String type, com.dklyntly.autoemc.core.JsonRecipeReader.Parsed parsed) {
        if (parsed == null || !isKnownItemId(parsed.output)) return null;
        CoreRecipe recipe = new CoreRecipe(id, type, parsed.output, parsed.outputCount);
        for (List<com.dklyntly.autoemc.core.JsonRecipeReader.Ref> refs : parsed.slots) {
            CoreRecipe.Slot slot = recipe.addSlot();
            for (com.dklyntly.autoemc.core.JsonRecipeReader.Ref ref : refs) {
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

    private static String recipeId(ResourceLocation recipeId, Recipe<?> recipe) {
        if (recipeId != null) {
            return recipeId.toString();
        }
        return recipe == null ? "<null>" : recipe.getClass().getName();
    }

    /**
     * Smithing keeps template, base and addition as internal fields. Read the
     * Ingredient fields by type so this works with mapped and production names.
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

        if (ingredients.size() < 2 || ingredients.size() > 3) {
            AutoEMCFileLogger.warn("Skipped a Smithing Table recipe: unexpected number of inputs (" + ingredients.size() + ").");
            return null;
        }

        return ingredients;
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
                GSON.toJson(new java.util.TreeMap<String, String>(provenance), writer);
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
        private final com.dklyntly.autoemc.core.FilterRules blacklist;
        private final com.dklyntly.autoemc.core.FilterRules whitelist;
        private final com.dklyntly.autoemc.core.FilterRules recipeBlacklist;
        private final com.dklyntly.autoemc.core.FilterRules noEmc;

        private ScanFilters() {
            AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
            for (String namespace : cfg.protectedNamespaces.get()) {
                if (namespace != null && !namespace.trim().isEmpty()) protectedNamespaces.add(namespace.trim().toLowerCase(Locale.ROOT));
            }
            blacklist = com.dklyntly.autoemc.core.FilterRules.parse(cfg.itemBlacklist.get());
            whitelist = com.dklyntly.autoemc.core.FilterRules.parse(cfg.itemWhitelist.get());
            List<String> recipes = new ArrayList<String>(cfg.recipeBlacklist.get());
            for (String legacy : cfg.ignoredRecipePatterns.get()) recipes.add(legacy.replace("*", ""));
            recipeBlacklist = com.dklyntly.autoemc.core.FilterRules.parse(recipes);
            noEmc = com.dklyntly.autoemc.core.FilterRules.parse(cfg.noEmcPatterns.get());
        }

        static ScanFilters fromConfig() {
            return new ScanFilters();
        }

        boolean mayPrice(String key, ItemStack stack) {
            return reason(key, stack) == null;
        }

        String reason(String key, ItemStack stack) {
            String id = com.dklyntly.autoemc.core.FilterRules.baseId(key);
            int colon = id.indexOf(':');
            String namespace = colon < 0 ? "" : id.substring(0, colon);
            if (protectedNamespaces.contains(namespace)) return "protectedNamespaces contains " + namespace;
            com.dklyntly.autoemc.core.FilterRules.TagLookup tags = itemId -> tagsOf(itemId, stack);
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
            ItemStack lookup = stack;
            if (lookup == null) {
                ResourceLocation location = ResourceLocation.tryParse(itemId);
                if (location == null || !BuiltInRegistries.ITEM.containsKey(location)) return result;
                lookup = new ItemStack(BuiltInRegistries.ITEM.get(location));
            }
            lookup.getTags().forEach(tag -> result.add(tag.location().toString()));
            return result;
        }
    }
    private static List<ItemStack> collectStacks(Item item, boolean includeNbtVariants) {
        List<ItemStack> stacks = new ArrayList<ItemStack>();

        if (includeNbtVariants) {
            AutoEMC.LOGGER.debug("AutoEMC: NBT variant collection uses the default stack for {} on Minecraft 1.20.1.",
                    itemId(item));
        }

        ItemStack stack = new ItemStack(item);
        if (!stack.isEmpty()) {
            stacks.add(stack);
        }
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(item);
        if (includeNbtVariants && itemId != null) {
            for (ItemStack synthesized : NbtMaterialResolverRegistry.synthesizeStacks(itemId, AutoEMCConfig.COMMON)) {
                if (synthesized != null && !synthesized.isEmpty() && stacks.size() < AutoEMCConfig.COMMON.maxNbtVariantsPerItem.get()) {
                    stacks.add(synthesized);
                }
            }
        }
        return stacks;
    }

    private static boolean matchesAny(String value, List<? extends String> patterns) {
        if (value == null || patterns == null) {
            return false;
        }
        String normalizedValue = value.toLowerCase(Locale.ROOT);
        for (String pattern : patterns) {
            String normalized = pattern == null ? "" : pattern.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty() && normalizedValue.contains(normalized)) {
                return true;
            }
        }
        return false;
    }

    private static Long configuredLong(String itemId, List<? extends String> entries) {
        if (itemId == null || entries == null) {
            return null;
        }
        for (String entry : entries) {
            if (entry == null) {
                continue;
            }
            int separator = entry.lastIndexOf('=');
            if (separator <= 0 || !itemId.equalsIgnoreCase(entry.substring(0, separator).trim())) {
                continue;
            }
            try {
                return Long.valueOf(entry.substring(separator + 1).trim());
            } catch (NumberFormatException ignored) {
                AutoEMC.LOGGER.warn("AutoEMC: ignored invalid fixed EMC override '{}'.", entry);
            }
        }
        return null;
    }

    private static String itemId(Item item) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        return id == null ? item.getClass().getName() : id.toString();
    }

    private static boolean isProtectedCheapFallback(ItemStack stack, AutoEMCConfig.Common cfg) {
        String itemId = stackToNss(stack).toLowerCase(Locale.ROOT);
        int nbtIndex = itemId.indexOf('{');
        if (nbtIndex >= 0) {
            itemId = itemId.substring(0, nbtIndex);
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

    private static String stackToNss(ItemStack stack) {
        return NormalizedKeys.item(stack, server.registryAccess());
    }

    private static List<Item> collectItems(TreeSet<String> itemIds) {
        List<Item> items = new ArrayList<Item>();

        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) {
                continue;
            }

            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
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
        return ScanFingerprint.of(server, SOLVER_VERSION, IntegrationBridge.collect(server));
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
        } catch (IOException | com.google.gson.JsonParseException error) {
            AutoEMC.LOGGER.warn("AutoEMC: unable to read recipe_solve_state.json.", error);
            return new SolveState();
        }
    }

    private static void writeState(SolveState state) {
        Path staged = null;
        try {
            Files.createDirectories(STATE_FILE.getParent());
            staged = Files.createTempFile(STATE_FILE.getParent(), "scan-state-", ".tmp");
            try (Writer writer = Files.newBufferedWriter(staged)) {
                GSON.toJson(state, writer);
            }
            try {
                Files.move(staged, STATE_FILE, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(staged, STATE_FILE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Unable to persist completed EMC scan state", error);
        } finally {
            if (staged != null) try { Files.deleteIfExists(staged); } catch (IOException ignored) { }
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
    }

    private static final class ProjectECompat {
        private static final Map<Class<?>, Method> GET_VALUE_METHODS =
                new HashMap<Class<?>, Method>();
        private static Class<?> itemInfoClass;
        private static Method itemInfoFromStackMethod;

        private static Object getEMCProxy() {
            try {
                return IEMCProxy.INSTANCE;
            } catch (Throwable error) {
                AutoEMC.LOGGER.warn("AutoEMC: ProjectE API was not available.", error);
            }
            return null;
        }

        private static long getValue(Object proxy, ItemStack stack) {
            if (proxy == null) throw new IllegalStateException("ProjectE EMC proxy unavailable");
            if (stack == null || stack.isEmpty()) {
                return 0L;
            }

            try {
                Method method = cachedMethod(GET_VALUE_METHODS, proxy.getClass(), "getValue");
                Object value = method.invoke(proxy, itemInfo(stack));
                if (value instanceof Number) {
                    return ((Number) value).longValue();
                }
            } catch (Throwable error) {
                throw new IllegalStateException("ProjectE EMC lookup failed; refusing to treat it as a missing value", error);
            }

            throw new IllegalStateException("ProjectE EMC lookup returned a nonnumeric result");
        }

        private static boolean hasValue(Object proxy, ItemStack stack) {
            return getValue(proxy, stack) > 0;
        }

        /**
         * The proxy service can exist briefly before ProjectE populates its
         * live mapping table. An empty table must never be treated as a real
         * "all items are missing" result.
         */
        private static boolean isMappingReady(Object proxy) {
            try {
            if (!GeneratedEmcIsolation.ready()) return false;
            Item[] anchors = {
                    Items.COBBLESTONE,
                    Items.COAL,
                    Items.IRON_INGOT,
                    Items.GOLD_INGOT,
                    Items.DIAMOND,
                    Items.REDSTONE,
                    Items.ENDER_PEARL,
                    Items.OBSIDIAN
            };
            int known = 0;
            for (Item anchor : anchors) {
                if (hasValue(proxy, new ItemStack(anchor))) {
                    known++;
                }
            }
            return known >= 4;
            } catch (RuntimeException error) {
                AutoEMC.LOGGER.warn("ProjectE readiness check failed: {}", error.toString());
                return false;
            }
        }

        private static Method cachedMethod(Map<Class<?>, Method> cache, Class<?> type, String name)
                throws ReflectiveOperationException {
            Method method = cache.get(type);
            if (method != null) {
                return method;
            }

            method = findMethod(type, name, itemInfoClass());
            cache.put(type, method);
            return method;
        }

        private static Object itemInfo(ItemStack stack) throws ReflectiveOperationException {
            Method method = itemInfoFromStackMethod;
            if (method == null) {
                method = itemInfoClass().getMethod("fromStack", ItemStack.class);
                method.setAccessible(true);
                itemInfoFromStackMethod = method;
            }
            return method.invoke(null, stack);
        }

        private static Class<?> itemInfoClass() throws ClassNotFoundException {
            Class<?> type = itemInfoClass;
            if (type == null) {
                type = Class.forName("moze_intel.projecte.api.ItemInfo");
                itemInfoClass = type;
            }
            return type;
        }

        private static Method findMethod(Class<?> type, String name, Class<?>... parameterTypes)
                throws NoSuchMethodException {
            Class<?> current = type;
            while (current != null) {
                try {
                    Method method = current.getMethod(name, parameterTypes);
                    method.setAccessible(true);
                    return method;
                } catch (NoSuchMethodException ignored) {
                    for (Class<?> iface : current.getInterfaces()) {
                        try {
                            Method method = iface.getMethod(name, parameterTypes);
                            method.setAccessible(true);
                            return method;
                        } catch (NoSuchMethodException ignoredInterface) {
                            // Keep searching superclasses.
                        }
                    }
                    current = current.getSuperclass();
                }
            }
            throw new NoSuchMethodException(name);
        }
    }

    private static final class BaselineRules {
        private final boolean enabled;
        private final Map<String, Long> itemValues;
        private final Map<ResourceLocation, Long> tagValues;
        private final BaselineRules reference;

        private BaselineRules() {
            this(true);
        }

        private BaselineRules(boolean configured) {
            AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
            enabled = cfg.useProjectEIntegrationBaselines.get();
            itemValues = new HashMap<String, Long>();
            tagValues = new HashMap<ResourceLocation, Long>();
            parseAssignments(configured ? cfg.projectEIntegrationBaselines.get()
                    : com.dklyntly.autoemc.integration.BundledIntegrationDefaults.baselines());
            reference = configured ? new BaselineRules(false) : null;
        }

        private Long customizedValueFor(ItemStack stack) {
            Long configured = rawValueFor(stack);
            return configured != null && !java.util.Objects.equals(configured, reference.rawValueFor(stack)) ? configured : null;
        }

        private static BaselineRules fromConfig() {
            return new BaselineRules();
        }

        private Long valueFor(ItemStack stack) {
            Long value = rawValueFor(stack);
            if (reference != null && net.neoforged.fml.ModList.get().isLoaded("projecteintegration")
                    && java.util.Objects.equals(value, reference.rawValueFor(stack))) return null;
            return value;
        }

        private Long rawValueFor(ItemStack stack) {
            if (!enabled || stack == null || stack.isEmpty()) {
                return null;
            }

            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id != null) {
                Long exact = itemValues.get(id.toString().toLowerCase(Locale.ROOT));
                if (exact != null) {
                    return exact;
                }
            }

            Long best = null;
            int bestDepth = -1;
            for (TagKey<Item> tagKey : stack.getTags().toList()) {
                Long value = tagValues.get(tagKey.location());
                if (value == null) continue;
                int depth = com.dklyntly.autoemc.core.BaselinePrecedence.depth(tagKey.location().getPath());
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
                    ResourceLocation tag = commonTagLocation(target.substring(1));
                    if (tag != null) {
                        tagValues.put(tag, value);
                    }
                } else {
                    itemValues.put(target, value);
                }
            }
        }
    }

    private static final class TagFallbackRules {
        private final boolean enabled;
        private final Map<String, Long> materialValues;
        private final Map<String, Double> formMultipliers;
        private final Set<String> acceptedNamespaces;
        private final Map<String, Double> oreVariantMultipliers;

        private TagFallbackRules() {
            AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
            enabled = cfg.useForgeTagFallback.get();
            materialValues = parseLongMap(cfg.tagFallbackMaterials.get());
            formMultipliers = parseDoubleMap(cfg.tagFallbackForms.get());
            acceptedNamespaces = parseStringSet(cfg.tagFallbackNamespaces.get());
            // NeoForge 1.21 uses the cross-loader `c` convention. Treat the
            // legacy `forge` setting as `c` so existing configs migrate safely.
            if (acceptedNamespaces.contains("forge")) {
                acceptedNamespaces.add("c");
            }
            oreVariantMultipliers = parseDoubleMap(cfg.oreVariantMultipliers.get());
        }

        private static TagFallbackRules fromConfig() {
            return new TagFallbackRules();
        }

        private Long valueFor(ItemStack stack) {
            if (!enabled || stack == null || stack.isEmpty()) {
                return null;
            }

            String itemId = stackToNss(stack).toLowerCase(Locale.ROOT);
            int nbtIndex = itemId.indexOf('{');
            if (nbtIndex >= 0) {
                itemId = itemId.substring(0, nbtIndex);
            }

            Long best = null;
            for (TagKey<Item> tagKey : stack.getTags().toList()) {
                Long value = valueForTag(tagKey.location(), itemId);
                if (value != null && (best == null || value.longValue() > best.longValue())) {
                    best = value;
                }
            }
            return best;
        }

        private Long valueForTag(ResourceLocation tag, String itemId) {
            if (tag == null || !acceptedNamespaces.contains(tag.getNamespace().toLowerCase(Locale.ROOT))) {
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

            double value = base.longValue() * multiplier.doubleValue();
            if ("ores".equals(form) || "raw_ores".equals(form)) {
                value *= oreVariantMultiplier(itemId);
            }

            return Math.max(1L, Math.round(value));
        }

        private double oreVariantMultiplier(String itemId) {
            double multiplier = 1.0D;
            for (Map.Entry<String, Double> entry : oreVariantMultipliers.entrySet()) {
                String fragment = entry.getKey();
                Double value = entry.getValue();
                if (fragment != null && value != null && itemId.contains(fragment)
                        && value.doubleValue() > multiplier) {
                    multiplier = value.doubleValue();
                }
            }
            return multiplier;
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

            if (result.isEmpty()) {
                result.add("c");
            }
            return result;
        }
    }

    private static ResourceLocation commonTagLocation(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location != null && "forge".equals(location.getNamespace())) {
            ResourceLocation modern = ResourceLocation.tryParse(com.dklyntly.autoemc.core.TagAliases.canonical(id));
            if (modern == null) modern = ResourceLocation.fromNamespaceAndPath("c", location.getPath());
            if (BuiltInRegistries.ITEM.getTag(TagKey.create(net.minecraft.core.registries.Registries.ITEM, modern))
                    .filter(tag -> tag.size() > 0).isPresent()) return modern;
        }
        return location;
    }

    private static final class TierRules {
        private static final int NONE = 0;
        private static final int STRONG = 1;
        private static final int VERY_STRONG = 2;
        private static final int OP = 3;

        private final Set<String> strongNamespaces;
        private final Set<String> strongItems;
        private final List<String> strongKeywords;
        private final Set<String> veryStrongNamespaces;
        private final Set<String> veryStrongItems;
        private final List<String> veryStrongKeywords;
        private final Set<String> opNamespaces;
        private final Set<String> opItems;
        private final List<String> opKeywords;

        private TierRules() {
            AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;

            strongNamespaces = normalizeSet(cfg.strongNamespaces.get());
            strongItems = normalizeSet(cfg.strongItems.get());
            strongKeywords = normalizeList(cfg.strongKeywords.get());

            veryStrongNamespaces = normalizeSet(cfg.veryStrongNamespaces.get());
            veryStrongItems = normalizeSet(cfg.veryStrongItems.get());
            veryStrongKeywords = normalizeList(cfg.veryStrongKeywords.get());

            opNamespaces = normalizeSet(cfg.opNamespaces.get());
            opItems = normalizeSet(cfg.opItems.get());
            opKeywords = normalizeList(cfg.opKeywords.get());
        }

        private static TierRules fromConfig() {
            return new TierRules();
        }

        private int getTier(String rawId) {
            if (rawId == null) {
                return NONE;
            }

            String itemId = rawId.toLowerCase(Locale.ROOT);
            int nbtIndex = itemId.indexOf('{');
            if (nbtIndex >= 0) {
                itemId = itemId.substring(0, nbtIndex);
            }

            int colon = itemId.indexOf(':');
            String namespace = colon >= 0 ? itemId.substring(0, colon) : "";
            String path = colon >= 0 ? itemId.substring(colon + 1) : itemId;

            int tier = NONE;

            if (matches(namespace, itemId, path, strongNamespaces, strongItems, strongKeywords)) {
                tier = STRONG;
            }
            if (matches(namespace, itemId, path, veryStrongNamespaces, veryStrongItems, veryStrongKeywords)) {
                tier = VERY_STRONG;
            }
            if (matches(namespace, itemId, path, opNamespaces, opItems, opKeywords)) {
                tier = OP;
            }

            return tier;
        }

        private long minimum(int tier) {
            AutoEMCConfig.Common cfg = AutoEMCConfig.COMMON;
            if (tier == STRONG) {
                return cfg.strongMinimumEmc.get();
            }
            if (tier == VERY_STRONG) {
                return cfg.veryStrongMinimumEmc.get();
            }
            if (tier == OP) {
                return cfg.opMinimumEmc.get();
            }
            return 0L;
        }

        private boolean matches(String namespace, String itemId, String path,
                                Set<String> namespaces, Set<String> items,
                                List<String> keywords) {
            if (namespaces.contains(namespace) || items.contains(itemId)) {
                return true;
            }

            // Whole words of the item path only, so "chaos" no longer matches every
            // item of a mod whose namespace happens to contain the word.
            List<String> words = java.util.Arrays.asList(path.split("[^a-z0-9]+"));
            for (String keyword : keywords) {
                if (!keyword.isEmpty() && (words.contains(keyword) || (keyword.contains("_") && path.contains(keyword)))) {
                    return true;
                }
            }

            return false;
        }

        private static Set<String> normalizeSet(List<? extends String> source) {
            Set<String> result = new HashSet<String>();
            for (String value : source) {
                if (value != null) {
                    String normalized = value.trim().toLowerCase(Locale.ROOT);
                    if (!normalized.isEmpty()) {
                        result.add(normalized);
                    }
                }
            }
            return result;
        }

        private static List<String> normalizeList(List<? extends String> source) {
            List<String> result = new ArrayList<String>();
            for (String value : source) {
                if (value != null) {
                    String normalized = value.trim().toLowerCase(Locale.ROOT);
                    if (!normalized.isEmpty() && !result.contains(normalized)) {
                        result.add(normalized);
                    }
                }
            }
            return result;
        }
    }
}

