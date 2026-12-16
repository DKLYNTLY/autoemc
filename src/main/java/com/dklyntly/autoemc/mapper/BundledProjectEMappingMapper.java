package com.dklyntly.autoemc.mapper;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.logging.AutoEMCFileLogger;
import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

public final class BundledProjectEMappingMapper implements EmcMapper {
    private static final Gson GSON = new Gson();
    private static final String[] RESOURCE_PATHS = new String[] {
            "assets/autoemc/mappings/projecte_1_20_1_mapping_conversions.json",
            "assets/autoemc/mappings/projecte_integration_custom_conversions_all_versions.json"
    };

    @Override
    public String id() {
        return "projecte_mappingdump";
    }

    @Override
    public boolean isApplicable() {
        return true;
    }

    @Override
    public boolean isEnabled(AutoEMCConfig.Common config) {
        return config.useBundledProjectEMappingConversions.get();
    }

    @Override
    public void collectConversions(ConversionSink sink) {
        for (String resourcePath : RESOURCE_PATHS) {
            collectConversionsFromResource(sink, resourcePath);
        }
    }

    private void collectConversionsFromResource(ConversionSink sink, String resourcePath) {
        InputStream stream = BundledProjectEMappingMapper.class.getClassLoader().getResourceAsStream(resourcePath);
        if (stream == null) {
            AutoEMC.LOGGER.warn("AutoEMC: bundled mapping conversion file '{}' was not found.", resourcePath);
            return;
        }

        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            JsonArray root = GSON.fromJson(reader, JsonArray.class);
            if (root == null) {
                return;
            }

            int index = 0;
            for (JsonElement element : root) {
                index++;
                if (element == null || !element.isJsonObject()) {
                    continue;
                }

                EmcConversion conversion = conversionFromJson(element.getAsJsonObject(), index);
                if (conversion != null) {
                    sink.add(conversion);
                }
            }
        } catch (IOException error) {
            AutoEMC.LOGGER.warn("AutoEMC: could not read bundled mapping conversion file '{}'.", resourcePath, error);
            AutoEMCFileLogger.warn("Could not read bundled ProjectE mapping conversions " + resourcePath
                    + " after " + error.getClass().getSimpleName() + ".");
        }
    }

    private EmcConversion conversionFromJson(JsonObject object, int index) {
        JsonArray ingredients = object.getAsJsonArray("ingredients");
        if (ingredients == null || ingredients.size() == 0) {
            return null;
        }

        EmcConversion conversion = new EmcConversion();
        conversion.mapperId = id();
        conversion.conversionId = stringMember(object, "group") + "/" + index;
        conversion.output = stringMember(object, "output");
        conversion.outputCount = Math.max(1, intMember(object, "count", 1));

        for (JsonElement ingredientElement : ingredients) {
            if (ingredientElement == null || !ingredientElement.isJsonObject()) {
                return null;
            }

            JsonObject ingredient = ingredientElement.getAsJsonObject();
            int count = intMember(ingredient, "count", 1);
            if (count <= 0) {
                return null;
            }

            conversion.inputs.add(new EmcConversion.Input(
                    stringMember(ingredient, "type"),
                    modernizeTagId(stringMember(ingredient, "type"), stringMember(ingredient, "id")),
                    count));
        }

        return conversion;
    }

    private static String modernizeTagId(String type, String id) {
        if ("tag".equalsIgnoreCase(type) && id.startsWith("forge:")) {
            return "c:" + id.substring("forge:".length());
        }
        return id;
    }

    private static String stringMember(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value == null || !value.isJsonPrimitive() ? "" : value.getAsString();
    }

    private static int intMember(JsonObject object, String name, int fallback) {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return value.getAsInt();
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
