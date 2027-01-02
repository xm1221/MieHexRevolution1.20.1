# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## 1.0.3.9+0.11.4 - 2027-01-02

### Fixed

- Restored Fabric 1.20.1 action tag paths (`data/hexcasting/tags/action/{can_start_enlighten,per_world_pattern,requires_enlightenment}.json`) alongside Forge's `data/hexcasting/tags/hexcasting/action/*.json`, fixing `miehex_revolution:realm/genesis` (Cleave the Heavens / 开天) and `miehex_revolution:interact` losing their Great Spell / per-world tags on Fabric, and added unit-test coverage for both tag paths.
- Documented the media cost (`15 + 0.08 × ticks` amethyst dust, 18.2–111 dust) of Embrace of the Void (`miehex_revolution:realm/banish`) across `zh_cn`, `en_us`, and `lzh` manual entries.

## 1.0.3.8+0.11.4 - 2026-12-28

### Fixed

- **World Keystone & Idea Realm Performance, Validation, and UX Overhaul (`#12`)**:
  - **Async Worldgen & Client Caches**: `FiniteRealmExpander` now dispatches biome & noise filling on `Util.backgroundExecutor()` using `WorldGenRegion`-scoped `StructureManager`s, pipelines chunk decoration while noise runs asynchronously, skips empty air sections when copying terrain, and caches both GUI dossier biome/elevation stats (`NoisePreviewTextureCache`) and 3D hologram samples (`RealmKeystoneBlockEntityRenderer`).
  - **State Sync, Automation & Server Validation**: Fixed `RealmKeystoneBlockEntity.load()` deserializing `isReturnGate` after reading `isCreated`; enforced `ownerUuid` checks across `ServerMessageHandler`, `RealmKeystoneMenu`, and `RealmKeystoneBlock.use`; clamped over-cap `targetRadius` when a formed Realm Sanctum is broken; validated/resampled server-side `paintNoiseChannelFromGui` bounds; throttled `IdeaRealmRuntime` day-time `SavedData` dirty writes on empty realms; prevented offhand Phials/Batteries from draining on world right-click while allowing output hoppers to extract drained media containers from `SLOT_FEEDER`; unblocked crouch-empty-hand Sanctum build projection when Biome Spirits are sealed; and routed `OpRealmTeleport` onto safe Return Gate arrival pads.
  - **Keystone / Sanctum Console UX & Game Design**: Separated the top-right Sanctum guide/boost badge from the live Keystone phase badge; replaced map hover tooltip occlusion with a dedicated status strip; added one-click procedural noise generation on empty channel slots (plus Void-mode cold-start banner and unused spirit refund on Void genesis); softened hand-painting brush headroom and expanded height preview contrast; added `READY` ritual casting guidance and an interactive Public/Private gate access pill in the `OPEN` dossier; made `RealmCinematicDirector` pause-aware in single-player with private-gate dwell auto-release; and updated `zh_cn`, `en_us`, and `lzh` manual/UI localizations.

### Added

- **Artificial Nature (`miehex_revolution:biome/set`, `WEST wedweaqqwq`, `vector →`)**:
  - Consumes one filled `BiomeSpiritItem` from the offhand and 1 Amethyst Dust to replace the 4×4×4 biome cell at the target vector (supporting existing and sculpted dynamic biomes via IdeaWork), with Patchouli entry (`artificial_nature`), `zh_cn` / `en_us` / `lzh` localizations, and unit tests.

- **Odin's Gambit (`miehex_revolution:eval_raven`, `EAST aweedww`, `list → many`)**:
  - Executes the given pattern list on an isolated stack initialized with the current Ravenmind (or `Null` if unset) and pushes the resulting stack back onto the caller's stack, complete with Patchouli entry (`list_patterns`) and `zh_cn` / `en_us` / `lzh` localizations.

- **Finite Idea Realm World Border (世界屏障)**:
  - Added per-dimension `WorldBorder` enforcement for finite Idea Realms (`RealmPortalSupport`, `FiniteRealmExpander`, `IdeaRealmRuntime`, `OpRealmBanish`), centered at `(8.0, 8.0)` with diameter `(2 * chunkRadius + 1) * 16` blocks flush against the outer chunk perimeter (with `warningBlocks = 0` / `warningTime = 0` to avoid permanent red vignette tint on compact `1×1` / `3×3` realms).
  - Outer-ring realm expansion smoothly animates the WorldBorder outward (`lerpSizeBetween`) for players inside the realm; `MixinPlayerListWorldBorder` (`PlayerList.sendLevelInfo`) and a server-tick drift guard keep each realm's client/server border isolated from the Overworld across dimension transfers, logins, respawns, server restarts, and Overworld `/worldborder` changes.
  - Centered `OpRealmBanish` player landing and VFX on `(8, 64, 8)` inside the `16×16` ephemeral domain barrier.

- **IdeaWork Integration (`ideawork` `0.1.1+1.20.1` bundled hard dependency) — Idea Realms, 6-Channel Blueprints & Staged Genesis**:
  - Added `RealmIota` (`❖`), `NoiseMapIota` (`≈`), and `RealmBlueprintIota` (`❖`), `MishapRealmOperation`, 5 custom `dimension_type`s (`idea_night`, `idea_twilight`, `idea_day`, `idea_end`, `idea_nether`), `IdeaRealmSavedData` persistence, and `IdeaRealmRuntime` (pigment sky tint sync + ephemeral expiry + restart custom stem restoration).
  - Replaced free-form `NoiseExpr` trees with a 6-channel 2D fBm `NoiseMap` + `RealmBlueprint` system wired into native MC 1.20.1 `NoiseRouter` (`flatCache`, derived `depth`), `MultiNoiseBiomeSource`, and Overworld `SurfaceRules` with per-slot defaults and void fallback, plus smoothstep `NoiseStamp` local shaping.
  - Added dual-layer Inline + `ClientTooltipComponent` preview rendering (`NoisePreviewTextureCache` LRU `DynamicTexture`s for 2D heatmaps/contours/stamps and 3D isometric terrain + 6-slot status) across both chat hover tooltips and inventory Iota-holder items (`MixinItemStack`).
  - Added `HexGenesisVfxRenderer` bridging IdeaWork's 5 genesis VFX presets to Hex Casting Conjure particles tinted with the caster's pigment RGB.
  - Added 7 Realm spells (`realm/create_blueprint` — Cleave the Heavens / 开天, `realm/teleport` — Ideal Threshold / 理念门径, `realm/banish` — Embrace of the Void / 虚空之拥, `realm/destroy` — Heavenfall / 天倾, `realm/contract` — Ideal Ward / 理念门禁, `realm/current`, `realm/preview_noise`) and 7 NoiseMap/Blueprint actions (`noise/create`, `noise/scale`, `noise/stamp`, `realm/blueprint`, `realm/blueprint_slot`, `realm/blueprint_sea`, `realm/blueprint_sky`).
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
