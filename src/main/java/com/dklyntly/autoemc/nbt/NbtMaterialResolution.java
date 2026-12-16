package com.dklyntly.autoemc.nbt;

public final class NbtMaterialResolution {
    private final String material;
    private final double multiplier;

    public NbtMaterialResolution(String material, double multiplier) {
        this.material = material;
        this.multiplier = multiplier;
    }

    public String material() {
        return material;
    }

    public double multiplier() {
        return multiplier;
    }
}
