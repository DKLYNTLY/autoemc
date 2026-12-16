package com.dklyntly.autoemc.mapper;

import com.dklyntly.autoemc.config.AutoEMCConfig;

public interface EmcMapper {
    String id();

    boolean isApplicable();

    boolean isEnabled(AutoEMCConfig.Common config);

    void collectConversions(ConversionSink sink);
}
