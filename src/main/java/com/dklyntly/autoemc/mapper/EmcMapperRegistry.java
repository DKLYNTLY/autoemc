package com.dklyntly.autoemc.mapper;

import com.dklyntly.autoemc.AutoEMC;
import com.dklyntly.autoemc.logging.AutoEMCFileLogger;
import com.dklyntly.autoemc.config.AutoEMCConfig;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class EmcMapperRegistry {
    // 1.21.1 uses IntegrationBridge's exact 8.4.0 data, never the legacy mixed-version dumps.
    private static final List<EmcMapper> MAPPERS = List.of();

    private EmcMapperRegistry() {
    }

    public static List<EmcConversion> collect(AutoEMCConfig.Common config) {
        List<EmcConversion> result = new ArrayList<EmcConversion>();
        if (!config.useMapperFramework.get()) {
            return result;
        }

        for (EmcMapper mapper : MAPPERS) {
            if (!mapper.isApplicable() || !mapper.isEnabled(config)) {
                continue;
            }

            ConversionSink sink = new ConversionSink();
            try {
                mapper.collectConversions(sink);
                result.addAll(sink.conversions());
                AutoEMCFileLogger.info("[AutoEMC] Mapper " + mapper.id()
                        + " collected " + sink.conversions().size() + " conversion(s).");
            } catch (RuntimeException error) {
                AutoEMC.LOGGER.warn("AutoEMC: mapper {} failed.", mapper.id(), error);
                AutoEMCFileLogger.warn("Mapper " + mapper.id()
                        + " failed after " + error.getClass().getSimpleName() + ".");
            }
        }

        return result;
    }
}
