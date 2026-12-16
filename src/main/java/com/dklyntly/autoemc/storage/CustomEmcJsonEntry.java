package com.dklyntly.autoemc.storage;

import com.google.gson.annotations.SerializedName;

public class CustomEmcJsonEntry {

    @SerializedName(value = "id", alternate = { "item" })
    public String item;
    public long emc;

    public CustomEmcJsonEntry() {
    }

    public CustomEmcJsonEntry(String item, long emc) {
        this.item = item;
        this.emc = emc;
    }
}
