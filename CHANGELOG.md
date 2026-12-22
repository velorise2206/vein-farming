# Changelog

All notable changes to **Vein Farming** are documented in this file.

---

## [2.2.1] — Vein-Miner Compatibility Overhaul & Bug Fixes

- **FTB Ultimine 1.20.1 & Multi-Version Fix:** Added dual-API reflection support for both legacy (`FTBUltimine.instance` / `FTBUltimineClient.keyBinding` on 1.20.1) and modern (`getInstance()` / `keyBindUltimine` on 1.21.1+ and 26.x) FTB Ultimine builds, fixing activation failures on 1.20.1 Forge and Fabric.
- **LiteMiner 4.10.0+ Compatibility:** Added reflection fallback for `LiteminerShapes.byIndex(int)` alongside legacy `Liteminer.WALKERS` for Minecraft 26.4+ releases.
- **Expanded Vein-Miner Keybind Bridge:** Added automatic keybind sharing for **Ore Excavation**, **Vein Mining**, **VeinMiner Hotkey**, **Diggus Maximus (Reborn)**, and **OneKeyMiner** (with server-side hold-state sync for OneKeyMiner).
- **Hard Left Shift Fallback:** Automatically falls back to Vein Farming's activation key (`Left Shift` / Sneak) whenever a companion mod's reflection bridge fails or its keybind is unbound, preventing activation lockouts.
- **Fixed Accidental Soil Excavation with Vein Miners:** Removed synthetic `BreakEvent` / `PlayerBlockBreakEvents.BEFORE` posts from `canModifyBlock()`, preventing FTB Ultimine and other break-event vein-mining mods from excavating underlying grass/dirt blocks during mass tilling, foliage clearing, or harvesting.
- **Fixed 1.20.1 Config Screen Scrollbar:** Overrode `getScrollbarPosition()` on `<1.21.1` so the scrollbar renders cleanly outside the 310px widgets instead of overlapping them.
- **Client Compat Diagnostics:** Logs a one-shot `[Vein Farming] Compat Check:` summary on world join showing detected companion mods and the active activation mode.

---

## [2.2.0] — Minecraft 26.x Ports & Visual Overhaul

- **Full Multi-Loader & 26.x Ports:** Added full support for Forge, NeoForge, and Fabric across 1.21.1, 1.21.11, 26.1.2, 26.2, and 26.3 alongside 1.20.1 (17 ports total).
- **Real 3D Ghost Models:** Replaced debug cubes with real textured, tinted 3D block models for tilling, water holes, seeds, and fruits.
- **Water & Ice Transparency Fix:** Switched ghost model rendering to `beaconBeam` (`depthWrite = false`), eliminating X-ray occlusion over water, ice, and stained glass.
- **Camera Occlusion Skip:** Automatically skips rendering ghost block models when the camera stands inside a preview block to prevent first-person view obstruction.
- **Anti-Flicker & Z-Fighting Fix:** Re-enabled Backface Culling, batched geometry into a single submit pass, and fine-tuned offsets (+0.004/+0.006) to eliminate flickering.
- **Cover Layer Offset:** Preview wireframes and ghost blocks automatically elevate above low surface covers (snow layers, leaf litter, petals).
- **Block Outline Fix:** Preserved vanilla block selection outline when holding tools/seeds near non-farm blocks; added destroy outline fallback for 1-block column crops (cactus, sugar cane, bamboo).
- **Smart Enclosed Water Holes:** Improved irrigation algorithm (`isWaterHoleContained`) to require solid surrounding walls, preventing water spills on slopes, cliffs, and terraces.
- **NeoForge Fluid API:** Integrated NeoForge Transfer API for fluid container interoperability.

---

## [2.1.0] — Multi-Loader Architecture & Fabric 1.20.1

- Refactored project into shared per-version `common/` modules with `PlatformBridge`.
- Added full Fabric 1.20.1 port alongside Forge 1.20.1, NeoForge 1.21.1, Fabric 1.21.1, and Fabric 1.21.11.
- Updated GitHub Actions CI and build scripts to support all 5 ports.

---

## [2.0.3] — Bug Fixes & Refinements

- Added claim protection across all mass farming actions.
- Improved water irrigation algorithm to prevent spills on slopes and terraces.
- Fixed stuck activation key detection and excluded non-tillable blocks.
- Optimized 2x2 sapling planting and melon/pumpkin layout near water.
- Enhanced performance with BFS chunk safety and fast-path rendering.
- Cleaned metadata and added multi-loader GitHub Actions CI.

---

## [2.0.2] — Bug Fixes & Refinements

- Added offhand seed selection support for ghost preview.
- Disallowed tilling grass foliage and avoided creating water holes on grass blocks.
- Added claim protection integration and reflection caching.
- Enhanced tool break safety to prevent breaking hoes during mass actions.
- Supported vertical sugar cane, bamboo, and cactus column harvesting with root preservation.

---

## [2.0.1] — Multi-Loader Expansion

- Ported Vein Farming to Minecraft Forge 1.20.1.
- Synchronized features across Forge 1.20.1, NeoForge 1.21.1, Fabric 1.21.1, and Fabric 1.21.11.
- Clarified activation key priority across FTB Ultimine, LiteMiner, and Standalone mode.

---

## [2.0.0] — Initial Multi-Loader Release

- Universal AOE farming toolkit for NeoForge 1.21.1, Fabric 1.21.1, and Fabric 1.21.11.
- Built-in Standalone mode with client-side in-world highlight outline preview.
- 2-Pass Hybrid Irrigation Grid for optimal water hole placement with 100% hydration guarantee.
- Smart mass planting with spatial geometry layouts (cross, checkerboard, spacing filters).
- Mass tilling, AOE bone meal, stem-protected fruit harvesting, and batch composting.

