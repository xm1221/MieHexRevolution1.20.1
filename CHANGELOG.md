# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## Unreleased

### Added

- **IdeaWork Integration (`ideawork` `0.1.1+1.20.1` bundled hard dependency) — Idea Realms, 6-Channel Blueprints & Staged Genesis**:
  - Added `RealmIota` (`❖`), `NoiseMapIota` (`≈`), and `RealmBlueprintIota` (`❖`), `MishapRealmOperation`, 5 custom `dimension_type`s (`idea_night`, `idea_twilight`, `idea_day`, `idea_end`, `idea_nether`), `IdeaRealmSavedData` persistence, and `IdeaRealmRuntime` (pigment sky tint sync + ephemeral expiry + restart custom stem restoration).
  - Replaced free-form `NoiseExpr` trees with a 6-channel 2D fBm `NoiseMap` + `RealmBlueprint` system wired into native MC 1.20.1 `NoiseRouter` (`flatCache`, derived `depth`), `MultiNoiseBiomeSource`, and Overworld `SurfaceRules` with per-slot defaults and void fallback, plus smoothstep `NoiseStamp` local shaping.
  - Added dual-layer Inline + `ClientTooltipComponent` preview rendering (`NoisePreviewTextureCache` LRU `DynamicTexture`s for 2D heatmaps/contours/stamps and 3D isometric terrain + 6-slot status) across both chat hover tooltips and inventory Iota-holder items (`MixinItemStack`).
  - Added `HexGenesisVfxRenderer` bridging IdeaWork's 5 genesis VFX presets to Hex Casting Conjure particles tinted with the caster's pigment RGB.
  - Added 10 Realm & Genesis spells (`realm/create_blueprint` — Cleave the Heavens / 开天, `realm/teleport`, `realm/banish`, `realm/destroy`, `realm/contract`, `realm/current`, `realm/genesis_island`, `realm/materialize_vista`, `realm/genesis_noise`, `realm/preview_noise`) and 8 NoiseMap/Blueprint actions (`noise/create`, `noise/scale`, `noise/stamp`, `realm/blueprint`, `realm/blueprint_void`, `realm/blueprint_slot`, `realm/blueprint_sea`, `realm/blueprint_sky`).
  - Blueprint realms (`realm/create_blueprint`) always use native Overworld multi-biome `SurfaceRules` without reading offhand seed items (non-block items like foci/spellbooks/staves no longer trigger terracotta fallback in local genesis either). Added adaptive contrast stretching for NoiseMap previews, explicit `seaLevel` / `skyPreset` selection on `RealmBlueprint`, fixed high Media pricing, synced server quota/limits config, action tags for Great Spells, Patchouli book entries, and `en_us` / `zh_cn` / `lzh` localizations.

## 1.0.3.7+0.11.4 - 2026-12-12

### Added

- **World Rendering & Parallax Windows** (`world_render`, powered by MieLib `0.0.4+1.20.1`):
  - Added 16 new patterns: `Render Line`, `Render Curve`, `Render Plane`, `Render Parametric Curve`, `Render Parametric Surface`, `Capture Vista`, `Project Vista`, `Render Window`, `Render Mesh Window`, `Render Parametric Window`, `Surveyor's Purification`, `Ephemera's Purification`, `Gaze's Distillation`, `Atelier's Reflection`, `Erase Render`, and `Erase All Renders`.
  - Added `RenderIota` and `VistaIota` iota types, `FrameParamCurve` / `FrameParamSurface` continuation frames, `MishapRenderLimit`, window cloning/overrides, and cross-dimension/distant snapshot support.
- **Engraved Items** (`EngravedItem` API, `EngravedItems` helpers, and `engrave_item` recipe):
  - Combine any `ItemStaff` or `ItemPackagedHex` (Cypher, Trinket, Artifact) with a `Thought-Knot` storing an `ImportsIota` (`Sigils`) to bind the sigils onto the item (recrafting with a new knot overwrites).
  - Engraved staves automatically apply/overwrite their sigils onto `CastingImage` when opening the casting grid (including shift-reset); engraved packaged hexes pre-apply their sigils before execution.
  - Model-level overlay rendering (`EngravedItemOverlayRenderer`) with Thought-Knot cord & sigil textures, `Engraved <Item>` naming, and Shift-expandable tag-only tooltips.
  - Almighty Staff (`almightly_staff:all_in_one`) compatibility: storing an `ImportsIota` on the active page automatically applies/clears it like an engraved staff without requiring crafting.
- Added creative mode tab registration (`Miehex_revolutionCreativeTabs`) for MieHex:Revolution items.

### Changed

- Moved the Raw Pigment (`custom_pigment`) Patchouli entry to the Great Work (`hexcasting:greatwork`) category and marked `sky_tint` and `world_render` entries as requiring Enlightenment (`hexcasting:enlightenment`).
- Polished `zh_cn`, `lzh`, and `en_us` localizations and Patchouli book signatures/layout (`world_render.json`, `imports.json`).

### Fixed

- Escaping (`Consideration` / `Introspection`–`Retrospection`) now takes precedence over active `ImportsIota` bindings, and escaped/undone/failed strokes are no longer highlighted as fired imports.
- Switching from an engraved staff to a normal staff now exits the staff's active `ImportsIota` while preserving manually executed or bound (`imports/bind_direct`) `ImportsIota`s.
- Isolated optional HexParse compatibility into `HexParseSigilsBridge`, fixed Forge `mods.toml` `clothConfig` property expansion and `fabric.mod.json` links, and resolved multiple action/mixin/chunk-loader/monitor/idea-shard edge cases.

## 0.0.1

### Added

- Initial version.
