package com.dklyntly.autoemc.mapper;

import java.util.ArrayList;
import java.util.List;

public final class EmcConversion {
    public String mapperId = "";
    public String conversionId = "";
    public String output = "";
    public int outputCount = 1;
    public enum Phase { RECIPE, BEFORE, AFTER, FIXED_CONVERSION }
    public Phase phase = Phase.RECIPE;
    public long fixedValue;
    /** Weighted normalized conversions preserve fluids, components, groups and returned-item credits. */
    public boolean normalized;
    public final List<Input> inputs = new ArrayList<Input>();

    public static final class Input {
        public String type = "";
        public String id = "";
        public int count = 1;

        public Input(String type, String id, int count) {
            this.type = type;
            this.id = id;
            this.count = count;
        }
    }
}
