package com.dklyntly.autoemc.mapper;

import java.util.ArrayList;
import java.util.List;

public final class ConversionSink {
    private final List<EmcConversion> conversions = new ArrayList<EmcConversion>();

    public void add(EmcConversion conversion) {
        if (conversion != null) {
            conversions.add(conversion);
        }
    }

    public List<EmcConversion> conversions() {
        return conversions;
    }
}
