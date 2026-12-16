package com.dklyntly.autoemc.storage;

import com.dklyntly.autoemc.AutoEMC;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

/**
 * Remembers, across restarts, the full set of registered item ids AutoEMC last
 * saw. If that set has changed (mods added/removed/updated) a rescan is due;
 * otherwise there's nothing new to fill in and AutoEMC can skip the work
 * (and skip triggering a data reload) entirely.
 */
public class ItemRegistryTracker {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type SET_TYPE = new TypeToken<TreeSet<String>>() {}.getType();
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("autoemc").resolve("known_items.json");

    public static Set<String> readKnown() {
        if (Files.exists(FILE)) {
            try (Reader reader = Files.newBufferedReader(FILE)) {
                TreeSet<String> parsed = GSON.fromJson(reader, SET_TYPE);
                if (parsed != null) {
                    return parsed;
                }
            } catch (IOException e) {
                AutoEMC.LOGGER.warn("AutoEMC: couldn't read known_items.json, treating as empty", e);
            }
        }
        return new TreeSet<>();
    }

    public static void writeKnown(Set<String> ids) {
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(FILE)) {
                GSON.toJson(new TreeSet<>(ids), SET_TYPE, writer);
            }
        } catch (IOException e) {
            AutoEMC.LOGGER.warn("AutoEMC: couldn't write known_items.json", e);
        }
    }
}
