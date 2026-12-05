package com.livingcanopy.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.livingcanopy.LivingCanopy;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Loaded from config/living_canopy.json. Public fields are the JSON keys. */
public final class LCConfig {
    // ---- the four requested options ----
    public double treeLifespanMultiplier = 1.0;   // scales every tree's lifespan
    public int maxForestDensity = 40;              // max living trees+saplings per 16x16 chunk
    public boolean enableFallenLogs = true;        // snags topple into decaying fallen logs
    public boolean enableSelfPlanting = true;      // seed dispersal + dropped saplings plant themselves

    // ---- tuning ----
    public boolean enabled = true;
    public int baseLifespanDays = 40;              // in-game days (24000 ticks) before death starts, x multiplier
    public int seedDispersalRadius = 8;
    public double seedDropChance = 0.25;           // per processing pass of a mature/ancient tree
    public double windInfluence = 0.6;             // 0 = isotropic, 1 = strongly downwind
    public int slopeSteps = 2;                     // how far seeds roll downhill
    public int crowdRadius = 3;
    public int crowdThreshold = 2;                 // stronger neighbours needed to wither a weak sapling
    public boolean scanExistingTrees = true;
    public int maxTreesPerTick = 2;                // global per-world budget
    public int processIntervalTicks = 1200;        // min ticks between updates of one tree
    public int scanChunksPerTick = 1;
    /** log block id -> sapling block id, for modded woods whose names don't follow the *_log / *_sapling convention. */
    public Map<String, String> saplingOverrides = new HashMap<>();
    /** Saplings that need a 2x2 group to grow (skip the 1x1 "young" visual). */
    public List<String> groupSaplings = new ArrayList<>(List.of("minecraft:dark_oak_sapling"));

    private static LCConfig INSTANCE = new LCConfig();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static LCConfig get() { return INSTANCE; }

    public static void load() {
        Path p = FabricLoader.getInstance().getConfigDir().resolve("living_canopy.json");
        try {
            if (Files.exists(p)) {
                LCConfig c = GSON.fromJson(Files.readString(p), LCConfig.class);
                if (c != null) INSTANCE = c;
            }
            INSTANCE.sanitize();
            Files.writeString(p, GSON.toJson(INSTANCE)); // writes defaults / back-fills new keys
        } catch (Exception e) {
            LivingCanopy.LOG.error("Could not read/write living_canopy.json, using defaults", e);
        }
    }

    private void sanitize() {
        treeLifespanMultiplier = Math.max(0.05, treeLifespanMultiplier);
        maxForestDensity = Math.max(1, maxForestDensity);
        baseLifespanDays = Math.max(1, baseLifespanDays);
        seedDispersalRadius = Math.max(1, Math.min(32, seedDispersalRadius));
        seedDropChance = Math.max(0, Math.min(1, seedDropChance));
        maxTreesPerTick = Math.max(1, maxTreesPerTick);
        processIntervalTicks = Math.max(20, processIntervalTicks);
        scanChunksPerTick = Math.max(1, scanChunksPerTick);
        if (saplingOverrides == null) saplingOverrides = new HashMap<>();
        if (groupSaplings == null) groupSaplings = new ArrayList<>();
    }
}
