package com.livingcanopy;

import com.livingcanopy.config.LCConfig;
import com.livingcanopy.registry.ModBlocks;
import com.livingcanopy.tree.TreeLifecycleManager;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LivingCanopy implements ModInitializer {
    public static final String MOD_ID = "living_canopy";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        LCConfig.load();
        ModBlocks.init();
        TreeLifecycleManager.init();
    }
}
