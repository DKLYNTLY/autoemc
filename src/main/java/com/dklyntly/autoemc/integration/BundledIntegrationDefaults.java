package com.dklyntly.autoemc.integration;
import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class BundledIntegrationDefaults {
    private BundledIntegrationDefaults() {}
    public static List<String> baselines() {
        try (InputStream stream = BundledIntegrationDefaults.class.getClassLoader().getResourceAsStream(
                "assets/autoemc/integration/baselines-8.4.0.json")) {
            if (stream == null) throw new IOException("Missing integration baselines");
            List<String> result = new ArrayList<>();
            JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonArray()
                    .forEach(value -> result.add(value.getAsString()));
            return result;
        } catch (IOException error) { throw new IllegalStateException(error); }
    }
}
