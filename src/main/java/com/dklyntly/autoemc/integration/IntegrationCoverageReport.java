package com.dklyntly.autoemc.integration;

import com.google.gson.GsonBuilder;
import net.neoforged.fml.loading.FMLPaths;
import java.io.IOException;
import java.nio.file.*;
import java.util.Map;
import java.util.TreeMap;

/** Persist the actual mapper outcomes alongside each successfully committed scan. */
public final class IntegrationCoverageReport {
    private IntegrationCoverageReport() {}
    public static void write(Map<String, String> coverage) {
        Path destination = FMLPaths.CONFIGDIR.get().resolve("autoemc/integration-coverage.json");
        Path staged = null;
        try {
            Files.createDirectories(destination.getParent());
            staged = Files.createTempFile(destination.getParent(), "coverage-", ".tmp");
            Files.writeString(staged, new GsonBuilder().setPrettyPrinting().create().toJson(new TreeMap<>(coverage)));
            try {
                Files.move(staged, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(staged, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Unable to persist integration coverage", error);
        } finally {
            if (staged != null) try { Files.deleteIfExists(staged); } catch (IOException ignored) { }
        }
    }
}
