package com.dklyntly.autoemc.storage;

import java.util.ArrayList;
import java.util.List;

/**
 * Mirrors the on-disk shape of ProjectE's config/ProjectE/custom_emc.json.
 * Kept as our own plain POJOs (rather than importing ProjectE's internal
 * CustomEMCParser classes) so this compiles fine against any ProjectE build.
 */
public class CustomEmcJsonFile {
    public List<CustomEmcJsonEntry> entries = new ArrayList<>();
    public String __comment = "Use the in-game commands to edit this file";
}
