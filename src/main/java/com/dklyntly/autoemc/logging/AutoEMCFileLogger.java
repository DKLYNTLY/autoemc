package com.dklyntly.autoemc.logging;

import com.dklyntly.autoemc.AutoEMC;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * A small, dependency-free AutoEMC-only debug log.
 *
 * Location:
 *   config/autoemc/autoemc-debug.log
 *
 * The prior session is preserved as:
 *   config/autoemc/autoemc-debug.previous.log
 *
 * This deliberately does not replace Forge/Minecraft's latest.log. It writes
 * only AutoEMC scan status, errors, and Smithing Table diagnostics, which makes
 * troubleshooting compact and easy to share.
 */
public final class AutoEMCFileLogger {

    private static final Object LOCK = new Object();
    private static final String DATE_PATTERN = "yyyy-MM-dd HH:mm:ss.SSS";

    private static boolean sessionStarted = false;
    private static Path logFile;

    private AutoEMCFileLogger() {
    }

    public static void startSession(String title) {
        synchronized (LOCK) {
            try {
                Path directory = FMLPaths.CONFIGDIR.get().resolve("autoemc");
                Files.createDirectories(directory);

                logFile = directory.resolve("autoemc-debug.log");
                Path previousLog = directory.resolve("autoemc-debug.previous.log");

                if (Files.exists(logFile)) {
                    Files.move(logFile, previousLog, StandardCopyOption.REPLACE_EXISTING);
                }

                sessionStarted = true;
                writeLine("INFO", "============================================================");
                writeLine("INFO", "AutoEMC dedicated debug log");
                writeLine("INFO", title);
                writeLine("INFO", "Current log: " + logFile.toAbsolutePath());
                writeLine("INFO", "Previous session: " + previousLog.toAbsolutePath());
                writeLine("INFO", "============================================================");
            } catch (IOException error) {
                sessionStarted = false;
                AutoEMC.LOGGER.warn("AutoEMC: could not create autoemc-debug.log.", error);
            }
        }
    }

    public static void info(String message) {
        write("INFO", message, null);
    }

    public static void warn(String message) {
        write("WARN", message, null);
    }

    public static void error(String message, Throwable error) {
        write("ERROR", message, error);
    }

    public static void smithingRecipe(String output, String inputs) {
        write("SMITHING-RECIPE", "output=" + output + " | inputs=" + inputs, null);
    }

    public static void smithingSolved(String output, long emc, String stage, String inputs) {
        write("SMITHING-SOLVED", "stage=" + stage + " | output=" + output
                + " | emc=" + emc + " | inputs=" + inputs, null);
    }

    public static void smithingFallback(String output, long emc, String reason) {
        write("SMITHING-FALLBACK", "output=" + output + " | emc=" + emc
                + " | reason=" + reason, null);
    }

    public static void fallbackSource(String itemId, long emc, String source) {
        write("FALLBACK-SOURCE", "item=" + itemId + " | emc=" + emc + " | source=" + source, null);
    }

    public static void emcConsistency(String stage, String recipeId, String output,
                                      long currentEmc, long recipeEmc, String inputs) {
        write("EMC-CONSISTENCY", "stage=" + stage + " | recipe=" + recipeId
                + " | output=" + output + " | current=" + currentEmc
                + " | recipe=" + recipeEmc + " | inputs=" + inputs, null);
    }

    private static void write(String level, String message, Throwable error) {
        synchronized (LOCK) {
            if (!sessionStarted) {
                return;
            }

            writeLine(level, message);

            if (error != null) {
                StringWriter text = new StringWriter();
                error.printStackTrace(new PrintWriter(text));

                for (String line : text.toString().split("\\r?\\n")) {
                    writeLine(level, line);
                }
            }
        }
    }

    private static void writeLine(String level, String message) {
        if (logFile == null) {
            return;
        }

        String timestamp = new SimpleDateFormat(DATE_PATTERN).format(new Date());
        String line = timestamp + " [" + level + "] " + message + System.lineSeparator();

        try {
            Files.write(logFile, line.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException error) {
            // Do not throw from a logger; a log-file problem must not stop EMC
            // calculation. latest.log will still contain the normal messages.
            AutoEMC.LOGGER.warn("AutoEMC: could not append to autoemc-debug.log.", error);
        }
    }
}
