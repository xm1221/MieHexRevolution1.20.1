# Changelog

## 1.0.10+1.21.1 - 2026-12-13

Synced with `main@b4e2c7d` and upgraded bundled/required `MieLib` to `0.0.4+1.21.1`:

### Added

- **World Rendering & Parallax Windows** (`world_render`, powered by MieLib `0.0.4+1.21.1`):
  - Added 16 patterns: `Render Line`, `Render Curve`, `Render Plane`, `Render Parametric Curve`, `Render Parametric Surface`, `Capture Vista`, `Project Vista`, `Render Window`, `Render Mesh Window`, `Render Parametric Window`, `Surveyor's Purification`, `Ephemera's Purification`, `Gaze's Distillation`, `Atelier's Reflection`, `Erase Render`, and `Erase All Renders`.
  - Added `RenderIota` and `VistaIota` (`MapCodec` + `StreamCodec`), `FrameParamCurve` and `FrameParamSurface` continuation frames, and `MishapRenderLimit`.
- **Engraved Items** (`EngravedItem` API, `EngravedItems`, `engrave_item` recipe, and `miehex_revolution:engraved_imports` `DataComponentType`):
  - Combine any Staff or Packaged Hex (`ItemCypher`, `ItemTrinket`, `ItemArtifact`) with a `Thought-Knot` storing an `ImportsIota` (`Sigils`) to bind sigils via item DataComponents (recrafting with a new knot overwrites).
  - Engraved staves apply/clear their `ImportsIota` on `CastingImage` (`staff_engraved_imports` image component); engraved packaged hexes pre-apply their sigils before execution.
  - Added `EngravedItemOverlayRenderer`, `Engraved <Item>` display name formatting, Shift-expandable tooltips, and Almighty Staff (`almightly_staff:all_in_one`) compatibility.
- Added `Miehex_revolutionCreativeTabs` creative tab entry builder for Fabric and NeoForge.

### Changed

- Updated Patchouli entries (`world_render.json`, `imports.json`, moved `custom_pigment.json` to `greatwork/`, marked `custom_pigment` and `sky_tint` as requiring `hexcasting:enlightenment`) and `en_us` / `zh_cn` / `lzh` localizations (preserving 1.21 `const/max` & `const/min` entries).
- Removed unused `ServerPlayerMixin` and duplicate pre-1.21 `data/hexcasting/tags/action/*.json` files.

### Fixed

- Ported `mutil-fixes` (`1000399`) and `MieHexRevolutionHelpers` (`e5288c2`) across actions, environments (`IdeaCastingEnv`, `FakeCastingEnv`), `ItemIdeaShard`, `IdeaBlock`/`IdeaBlockEntity`, `CustomPigmentRenderer`, `IdeaItemAppearance`, and `RendererHelper`.
- Escaping (`Consideration` / `Introspection`–`Retrospection`) takes precedence over active `ImportsIota` bindings, and failed/escaped/undone strokes are no longer highlighted as fired imports.

## 1.0.8+1.21.1 (hotfix, version unchanged)

- Fix: first join of a singleplayer world after game start kicked the player with
  "Invalid player data" (`ArrayIndexOutOfBoundsException: Index 21 out of bounds for length 21`
  in `Player.defineSynchedData`, plus the `defineId called for: class Player from class
  RemoteCastDataKeys` warning). The remote-cast execution colour `EntityDataAccessor` was
  registered lazily from `RemoteCastDataKeys` while the first `Player` was already being
  constructed. It is now a `@Unique static final` field in `MixinPlayerSyncedData`, so it is
  registered during `Player`'s static init; other code reads/writes it through the
  `RemoteCastColorHolder` duck interface.
