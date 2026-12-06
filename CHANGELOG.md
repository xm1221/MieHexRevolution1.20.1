# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## Unreleased

### Added

- Engraved Items (`EngravedItem` API & `EngravedItems` helpers): combine any `ItemStaff` or `ItemPackagedHex` (Cypher, Trinket, Artifact) with a `Thought-Knot` storing an `ImportsIota` (`Sigils`) to bind the sigils onto the item (recrafting with a new knot overwrites).
- Engraved staves automatically apply/overwrite their sigils onto `CastingImage` when opening the casting grid (including shift-reset); engraved packaged hexes pre-apply their sigils before execution.
- Model-level overlay rendering (`EngravedItemOverlayRenderer`) with Thought-Knot cord & sigil textures, `Engraved <Item>` naming, and Shift-expandable tag-only tooltips.
- Almighty Staff (`almightly_staff:all_in_one`) compatibility: storing an `ImportsIota` on the active page automatically applies/clears it like an engraved staff without requiring crafting.

### Fixed

- Escaping (`Consideration` / `Introspection`–`Retrospection`) now takes precedence over active `ImportsIota` bindings, and escaped/undone/failed strokes are no longer highlighted as fired imports.
- Switching from an engraved staff to a normal staff now exits the staff's active `ImportsIota` while preserving manually executed or bound (`imports/bind_direct`) `ImportsIota`s.

## 0.0.1

### Added

- Initial version.
