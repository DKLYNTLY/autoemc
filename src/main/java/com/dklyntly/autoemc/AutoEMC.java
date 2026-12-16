package com.dklyntly.autoemc;

import com.dklyntly.autoemc.config.AutoEMCConfig;
import com.dklyntly.autoemc.scanner.EMCAutoFiller;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * AutoEMC scans recipes after ProjectE finishes normal EMC mapping and derives
 * EMC values for items ProjectE did not manage to value.
 */
@Mod(AutoEMC.MODID)
public class AutoEMC {

    public static final String MODID = "autoemc";
    public static final Logger LOGGER = LogManager.getLogger(MODID);

    public AutoEMC(ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.COMMON, AutoEMCConfig.COMMON_SPEC);
        NeoForge.EVENT_BUS.register(EMCAutoFiller.class);
    }
}
