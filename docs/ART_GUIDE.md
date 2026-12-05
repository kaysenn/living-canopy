# Art guide

Placeholder 16x16 textures are already generated so the mod runs. Replace them with real art.

## What you do NOT need to model
* Sapling and Young Tree: built from the species' own vanilla logs/leaves (1x1 trunk, 3-4 high, plus-shaped canopy).
* Ancient Tree: vanilla logs + thicker base + root-flare logs + moss carpet/moss block/podzol + vines. No new models.
  (Optional upgrade: see "Ancient bark" below.)

## What you DO need (Dying / Dead / Fallen) - all in assets/living_canopy/textures/block/
| File | Used by | Spec |
|---|---|---|
| senescent_leaves.png | Dying leaves, all species | GREYSCALE leaf, transparent holes, ~110-230 grey. It is tinted in code (4 tints by `decay`), so do NOT colour it. |
| snag_log.png | Dead snag side | Stripped-log shape, desaturated silver-grey (#7A7872 base), vertical cracks, darker knots |
| snag_log_top.png | Dead snag ends | Grey rings, hollow dark centre |
| rotting_log_0..3.png | Fallen log, side | 0 = fresh grey-brown, 1 = soft/dark with first moss, 2 = spongy, orange fungus, heavy moss, 3 = near-collapsed, black holes, mostly moss |
| rotting_log_top.png | Fallen log ends | Dark brown ring, crumbly |

Steps:
1. Open vanilla `stripped_oak_log.png` / `oak_leaves.png` from the client jar as a reference grid.
2. Leaves: desaturate to greyscale, boost contrast, punch extra transparent pixels. Save as `senescent_leaves.png`.
3. Snag: take `stripped_oak_log.png`, desaturate ~80%, add 2-3 vertical crack lines (1px, dark). Save both side and top.
4. Rotting stages: start from `snag_log.png`, shift hue to brown, then paint progressively more moss pixels (#3D6B2A) and holes (#1E1610) per stage. Keep the silhouette identical so stage swaps don't flicker.
5. Keep file names; models/blockstates already point at them. Tint colours live in `LivingCanopyClient.DECAY_COLORS`.
6. For animated/connected look, add `.mcmeta` only if you really need it - not required.

## Optional: ancient bark
Add `ancient_log` block variants if you want a distinct bark: copy `snag_log` block + models, point the textures at your bark,
then in `TreeBuilder.makeAncient` place that block instead of `trunk` for the added trunk/root blocks.
