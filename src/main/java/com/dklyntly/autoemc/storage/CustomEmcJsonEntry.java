package com.dklyntly.autoemc.storage;

public class CustomEmcJsonEntry {

    public String item;
    public long emc;

    public CustomEmcJsonEntry() {
    }

    public CustomEmcJsonEntry(String item, long emc) {
        this.item = item;
        this.emc = emc;
    }
}
