# Living Canopy (Fabric 1.21.1, Yarn mappings, Java 21)

Gives every tree a life cycle: seed -> sapling -> young -> mature -> ancient -> dying -> snag -> fallen log -> humus.

## Directory structure
```
living-canopy/
├─ build.gradle / gradle.properties / settings.gradle
├─ docs/ART_GUIDE.md
└─ src/main
   ├─ java/com/livingcanopy
   │  ├─ LivingCanopy.java            common entrypoint
   │  ├─ LivingCanopyClient.java      leaf tint (DECAY -> colour) + render layer
   │  ├─ config/LCConfig.java         config/living_canopy.json
   │  ├─ registry/ModBlocks.java      snag_log, rotting_log, senescent_leaves
   │  ├─ block/{RottingLogBlock,SenescentLeavesBlock}.java
   │  ├─ tree/
   │  │  ├─ TreeStage.java            enum + lifespan-fraction thresholds
   │  │  ├─ TreeData.java             ONE small record per tree (the "lightweight data object")
   │  │  ├─ TreeState.java            PersistentState + chunk index + work queues
   │  │  ├─ TreeLifecycleManager.java staggered scheduler, transitions, growth rate, overcrowding
   │  │  ├─ TreeBuilder.java          all world edits (young, ancient, dying, snag, topple, decay)
   │  │  ├─ TreeScanner.java          chunk-load hook + randomized initial ages
   │  │  ├─ SeedDispersal.java        wind/slope dispersal + germination rules
   │  │  └─ Species.java              log <-> sapling <-> leaves resolution, biome fit
   │  └─ mixin/{SaplingBlockMixin,ItemEntityMixin}.java
   └─ resources
      ├─ fabric.mod.json, living_canopy.mixins.json
      ├─ assets/living_canopy/{blockstates,models,textures,lang}
      └─ data/{living_canopy/loot_table/blocks, minecraft/tags/block}
```

## Performance model
* No block ticks, no per-leaf/log logic. Trees are `TreeData` records keyed by anchor block in a per-world `PersistentState`.
* A chunk index (`byChunk`) gives O(1) neighbour/density queries; only trees in loaded chunks sit in the round-robin queue.
* Budget: `maxTreesPerTick` (default 2) per world per tick, each tree at most once per `processIntervalTicks` (default 1 min).
* Age = elapsed world time x growth rate, so unloaded/lagging trees catch up in one pass; no work is "lost".
* World edits (flood fill, placing blocks) happen only on a stage change or an occasional upkeep pass.
* Chunk scanning: queued from CHUNK_LOAD, 1 chunk/tick, skips sections with no logs (`ChunkSection.hasAny`), once per chunk (persisted).

## Mod compatibility
* Logs/leaves/dirt detected by tags (`#minecraft:logs|leaves|dirt`). Maturation calls the sapling's own `SaplingBlock#generate`, so modded species grow with their own generators.
* Log -> sapling resolved by naming convention; override in config `saplingOverrides` (`"mod:weird_log": "mod:weird_sapling"`). Unknown species still age/die, they just don't disperse seeds or show the young stage.
* `snag_log` / `rotting_log` / `senescent_leaves` are added to the vanilla tags.

## Known limits (be honest with yourself before shipping)
* Not compiled in the environment that generated it - expect a handful of Yarn name tweaks on first build.
* 2x2 species (dark oak) skip the young stage and only mature from a 2x2 group of saplings; lone ones wither after 3 failed attempts.
* Leaves ownership uses vanilla `distance`; in very dense canopies, tied leaves can be thinned by either neighbour.
* PersistentState rewrites the whole tree list on save. Fine up to ~100k trees; beyond that, split per chunk using Fabric Data Attachments.
