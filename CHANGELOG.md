# ⚔️ RoyItems — Changelog

## [2026.1.20] - 2026-12-25

### 🚀 Fixed
* **Fixed `CONSUMABLE` Enchantment Extraction (`remove-enchants`) Drag-and-Drop Bug:**
  * Fixed the issue where dragging a `remove-enchants` consumable onto Vanilla or EcoEnchants gear always failed with *"target equipment changed or is invalid"*.
  * Safely schedules opening the extraction GUI on the entity thread outside `InventoryClickEvent` (matching `remove-gems` and ensuring full Paper, Spigot, Purpur, Leaf, and Folia stability without cursor/slot desync).
  * Fixed page-switching closing the previous GUI from clearing the active extraction session, matched enchantments by both instance and `NamespacedKey` for EcoEnchants/registry-reload reliability, updated removal/downgrade to apply cleanly via `ItemMeta`, hardened consumable validation, and added clear diagnostic logging if an extraction is ever aborted.

### ✨ Improved
* **Minecraft 26.4+ Compatibility & Removal-Safe APIs:**
  * Eliminated deprecated-for-removal API usages across `RoyItems`: migrated attribute lookups strictly to `Registry.ATTRIBUTE`, replaced `Sound.getKey()` with `Registry.SOUNDS.getKey(...)`, replaced `EntityEffect.HURT` with `LivingEntity.playHurtAnimation(0.0f)`, and migrated anvil repair cost handling to `AnvilView`.
  * Verified zero usage of deprecated/removed Paper 26.4 APIs (`Conversable`, `ProjectileCollideEvent`, `IllegalPacketEvent`, or direct `bukkit.yml`/`spigot.yml` file access).

---

## [2026.1.19] - 2026-12-09

### 🌟 Highlights
* **High-Player-Count Custom Skills Performance Optimization:** Re-engineered Custom Skills visual, targeting, condition, and task execution paths to keep server TPS and client FPS smooth during large-scale combat—while **100% preserving all gameplay mechanics** (damage, healing, potions, teleports, cooldowns, activation chances, and MythicMobs calls).

### ✨ Added
* **Adaptive Quality Controller (`custom-skills.adaptive-quality` in `config.yml`):**
  * Automatically scales cosmetic particle density across `FULL`, `REDUCED`, and `MINIMAL` tiers based on live server TPS and MSPT, with configurable hold timers (`downgrade-hold-seconds`, `upgrade-hold-seconds`) to prevent rapid flickering.
  * Strictly separates gameplay-essential effects from cosmetic/audio effects so combat balance is never affected under load.
* **Player Visual Toggle (`/ri skilleffects [full|reduced|off]` & `/skilleffects`):**
  * Allows players (with `royitems.skilleffects`) to choose `FULL`, `REDUCED`, or `OFF` skill visual density for themselves—persisted across sessions without affecting gameplay or damage.
* **Admin Skill Diagnostics (`/ri skills stats` & `/ri skills reset`):**
  * Displays live Custom Skills execution rate, current adaptive quality tier, TPS/MSPT, active tasks, particles sent vs saved (LOD/budget), deduplicated sounds, target cache hit/miss ratio, and Top 5 most executed skills.
  * Added **heavy-skill load warnings** (`custom-skills.heavy-skill-warnings`) on startup and `/ri reload` to flag overly large `points`, `amount`, `radius`, or `repeat` values.
* **7-Language Localization:** Added all new skill visual toggle and stats messages across `de-DE`, `en-US`, `es-ES`, `ja-JP`, `ko-KR`, `ru-RU`, and `vi-VN`.

### 🚀 Improved
* **Precomputed Particle Geometry, Distance LOD & Per-Viewer Budgets:**
  * Geometric effects (`particlering`, `particlesphere`, `particleorbital`, `particletornado`, `particlelinehelix`, `particlelinering`, `atom`, `smokeswirl`) now use precomputed unit-coordinate tables and single-pass viewer filtering, reducing shape math overhead by ~90% in 60-player benchmarks.
  * Added per-viewer per-tick particle caps (`viewer-budget-per-tick`), distance-based LOD scaling (`particles.lod`), spatial sound deduplication (`sound-dedup`), and visual-only micro-throttling (`visual-throttle-ms`).
* **Smart Targeter & Condition Caching:**
  * Added short-lived per-tick targeter spatial caching (Folia-region-safe), pushed entity predicates directly into nearby entity queries, optimized cone/line/ring math, and automatically ordered pure boolean conditions from cheapest to most expensive.
  * Added a global active skill task cap (`max-active-tasks-global`) and eliminated stream allocations on hot effect-dispatch paths.

---

## [2026.1.18] - 2026-12-08

### 🚀 Fixed
* **Minecraft 1.21.9+ / 26.2 (Leaf / Paper) Particle Compatibility:**
  * Fixed `IllegalArgumentException: missing required data class java.lang.Float` when Custom Skills (`particlering`, `particlesphere`, `particle`, etc.) or Cosmetic PETs spawn particles requiring extra data (`Float`, `Integer`, `Color`, `DustOptions`, `DustTransition`, or `Trail`).
  * Added automatic safe default particle data resolution and exception protection so timer-based and combat skill tasks never crash or spam console warnings.

---

## [2026.1.17] - 2026-12-08

### 🌟 Highlights
* **Cosmetic `PET` Companions (10 Built-in Animations):** Valid equipped `PET` items (in main inventory or `stats-inventories`) now render as smooth, non-persistent `ItemDisplay` companions orbiting, floating, or trailing around players—purely cosmetic with zero combat or stat interference.
* **Fixed `PET` Passive Stats, Skills & Effects Parity:** `PET` items now grant stats, Custom Skills, and potion effects consistently across both main inventory storage and `stats-inventories`, matching `TALISMAN` behavior without double-counting.

### ✨ Added
* **Cosmetic `PET` Display System (`cosmetic-pets` in `config.yml` & `pet-animations/`):**
  * **10 Ready-to-Use Animations:** `SHOULDER_FLOAT`, `HALO_SPIN`, `ORBIT`, `LOYAL_TRAIL`, `SPIRAL`, `FIGURE_EIGHT`, `WING_FORMATION`, `FLUTTER`, `HOP_COMPANION`, and `CONVOY_CHAIN`, plus unlimited custom animations in `plugins/RoyItems/pet-animations/` (with recursive subfolder scanning and `_example-animation.yml`).
  * **Multi-PET Smart Formation & Smooth States:** Displays up to `max-visible-pets` (default `3`) with automatic spacing scaled to each PET's size, smooth transitions across idle, walk, sprint, jump/fall, swim, Elytra, vehicles, sleep, sneak, and teleportation, plus per-PET `cosmetic:` overrides in `item/PET.yml` (includes sample `guardian_cub`).
  * **Player Customization Menu (`/pet` / `/ri pet`):** TriumphGUI menu and quick subcommands (`scale`, `animation`, `toggle`, `others`, `names`, `side`, `showcase`) allowing players to adjust scale within Admin bounds (`0.5`–`1.5`, step `0.1`), choose animations (with optional `royitems.pet.animation.<id>` rank permissions), switch left/right shoulder, toggle floating `TextDisplay` names, cycle cosmetic PET skins, hide in combat, or enable FPS performance mode—persisted in your configured `YAML`, `SQLITE`, or `MYSQL` storage.
  * **Reactive Visuals & Performance Protection:** Skill activation reactions, idle emotes (including looking toward combat targets), `ItemTier` rarity glow/particles, `disabled-worlds`, automatic hiding in Spectator/Invisible/Vanish, TPS/viewer-based Auto-Throttle, orphan entity cleanup, full Folia compatibility, and new PlaceholderAPI placeholders (`%royitems_pet_visible_count%`, `%royitems_pet_animation%`, `%royitems_pet_scale%`, `%royitems_pet_enabled%`).
* **7-Language Localization:** Added all new Cosmetic PET messages and GUI labels across `de-DE`, `en-US`, `es-ES`, `ja-JP`, `ko-KR`, `ru-RU`, and `vi-VN` without overwriting existing server translations.

### 🚀 Improved & Fixed
* **Fixed `PET` Buffing in Main Inventory & `stats-inventories`:**
  * Unified `PET` with `TALISMAN` as a passive inventory & gear type across stat calculation, Custom Skills, and potion effects (`pet-stats` config added for `max-active-in-main-inventory` and `allow-duplicate-id-in-main-inventory`), ensuring `max-health` and other stats stack cleanly onto existing player stats and never double-count between main inventory and `stats-inventories`.

---

## [2026.1.16] - 2026-12-08

### 🌟 Highlights
* **Virtual Stats Inventories (`stats-inventories/`):** Create unlimited virtual accessory bags where players can store `TALISMAN` and `PET` items to gain passive stats, Resonance set bonuses, and Custom Skills—alongside main inventory support.
* **Consumable Gem Removal (`remove-gems`) & Customizable GUI:** Drag and drop `CONSUMABLE` gem extractors onto socketed gear to safely remove `GEM_STONE`s with configurable return chances and a fully customizable GUI (`gui/remove-gems-gui.yml`).
* **Upgraded Gem Socketing Lore & Base-Stat Matching:** Fixed `#sockets#` lore display, fixed gem stat resolution, and added `#base# (+#gem#)` stat bonus formatting where gems only boost stats the base item already possesses.

### ✨ Added
* **Virtual Stats Inventories System (`plugins/RoyItems/stats-inventories/`):**
  * Supports unlimited bag configs organized in recursive subfolders (includes sample `accessories.yml`).
  * Dynamic shortcut command aliases (e.g. `/accessories`, `/acc`, `/bag`) without editing `plugin.yml`, plus `/ri stats-inventories open <player> [id]` (supports console and admin offline inspection), `list`, and `migrate <YAML|SQLITE|MYSQL> <YAML|SQLITE|MYSQL>`.
  * Three storage backends (`YAML`, `SQLITE`, `MYSQL`) with Base64 item preservation, username rename sync, optimistic locking, and anti-dupe protection across simultaneous viewers.
  * Configurable per-slot unlock requirements (`PERMISSION`, `VAULT`, `PLAYERPOINTS`, `EXCELLENTECONOMY_<ID>`, `EXP`, `ITEM`), bag-level `stat-caps`, `resonance-bonuses`, combat/swap cooldowns, `disabled-worlds`, `drop-on-death`, audit logging, custom sounds/particles, PlaceholderAPI support in titles/icons, and `%royitems_statsinv_*%` placeholders.
  * Full integration with item Expiration, LiveUpdate, and `custom-skills/_example-skill.yml` documentation.
* **Gem Stone Removal (`remove-gems`) for `CONSUMABLE` Items:**
  * Configure `remove-gems` (`enabled`, `chance`, `return-gem`, `protect-default-gems`, `item-whitelist`, `gem-whitelist`) on any `CONSUMABLE`, with a ready-to-use `gem_extraction_chisel` example in `item/CONSUMABLE.yml`.
  * Added `gui/remove-gems-gui.yml` to customize layout, pagination, preview item, gem icons, decorations, placeholders, and sounds with zero hardcoded UI.
* **Gem Socketing Display Config (`gem-socketing` in `config.yml`):**
  * Added `only-matching-base-stats`, `stat-bonus-display` (`flat-format`, `negative-flat-format`, `percent-format`, `negative-percent-format`), and global fallback `sockets-format`.
* **Complete 7-Language Localization:** Added all new virtual inventory and gem removal messages across `de-DE`, `en-US`, `es-ES`, `ja-JP`, `ko-KR`, `ru-RU`, and `vi-VN` without overwriting existing translations.

### 🚀 Improved & Fixed
* **Fixed `#sockets#` Lore & Gem Stat Calculation:**
  * Item configs now accept both `gem-socket` and `gem-sockets` / `sockets`, and `lore-format/default.yml` includes `sockets-format` by default so `#sockets#` renders reliably out of the box (both standalone and inline).
  * Fixed socketed `GEM_STONE`s with custom display names failing to grant stats, prevented socketing onto stacked target items (`amount > 1`), and ensured gem stats only apply to matching base stats on the target item (`#base# (+#gem#)`).

---

## [2026.1.15] - 2026-12-02

### 🌟 Highlights
* **Customizable `#expiration#` Lore Tag (`expiration-format`):** Control exactly how item expiration timers and dates appear in `lore-format` with zero hardcoded text.
* **Anti-Exploit Expiration Security:** Closed inventory, container, shulker box, bundle, hopper, crafting, and equipment bypasses so expired items can never be frozen, extended, or used anywhere.

### ✨ Added
* **Configurable `#expiration#` Lore Display:**
  * Place `#expiration#` in your `lore-format` file (standalone or with a label) and customize every part under `expiration-format:` (`active`, `expired`, `permanent`, localized time `units`, `unit-separator`, `max-units`, `show-zero-units`, `date-format`, and `timezone`).
  * Supports `#time#`, `#date#` (exact expiration date/time), `#days#`, `#hours#`, `#minutes#`, and `#seconds#`.
  * Automatically hides the entire line (including labels) when an item has no expiration (`permanent: ""`), while keeping existing servers' default display identical if unconfigured.
  * Updated `lore-format/_example.yml` and default `lore-format` templates with clear setup instructions.

### 🚀 Improved & Fixed
* **Complete Anti-Exploit Expiration Enforcement:**
  * Blocked expired items from granting stats, triggering Custom Skills, being consumed/redeemed, socketing gems, extracting enchantments, or being used in Crafting Stations, Vanilla crafting, Anvils, Grindstones, Smithing Tables, Furnaces, and Brewing Stands.
  * Added expiration checks and automatic cleanup across login, `/ri reload`, dropping/picking up, merging stacks, swapping hands (`F` key), number-key swaps, dragging, opening/closing chests/Ender Chests/containers, inside nested Shulker Boxes and Bundles, Hoppers, Droppers, Dispensers, Item Frames, Armor Stands, death drops, respawn, and world changes.
  * Prevented merging stacks with different expiration timestamps, fixed newly crafted items missing their initial expiration countdown in lore, preserved permanent status on existing items when adding `expired:` to old configs, and wired `performance.expiration-check-interval` from `config.yml`.
  * **Admin Note:** Players with `royitems.item.expired.bypass` still keep their physical items from being deleted, but expired items no longer grant gameplay stats, skills, or crafting benefits.

---

## [2026.1.14] - 2026-11-30

### 🌟 Highlights
* **Dynamic Combat Placeholders (`#damage#`, `#health#`, `#max-health#`):** Use live damage and health values directly inside your Custom Skills formulas, conditions, chances, and messages.
* **Automatic `#skills#` Lore Tag:** Replace manual per-skill lore tags with a single `#skills#` placeholder that lists every skill on an item automatically.
* **MythicMobs Skill Integration (`mythicmobskills` / `mmskills`):** Trigger MythicMobs skills straight from RoyItems skills with zero required dependencies.
* **Accurate Skill DPS on Training Dummies:** Fixed Training Dummy DPS tracking for Custom Skills and separated DPS sessions per player.

### ✨ Added
* **New Custom Skills Placeholders:**
  * Added `#damage#`, `#health#`, and `#max-health#` (plus explicit `#self-health#`, `#self-max-health#`, `#target-health#`, and `#target-max-health#`) for use in skill effects, math formulas, `chances`, conditions, and messages.
  * Automatically adapts to the trigger (damage dealt & target health when attacking, incoming damage & your own health when taking damage, `0` on non-damage triggers) and updates immediately if an earlier `modifydamage` effect changes damage.
* **Automatic `#skills#` Lore Placeholder:**
  * Place `#skills#` on its own line in your `lore-format` file to automatically render all skills attached to an item in the exact order listed under `skills:`, with full support for multi-line skill descriptions.
  * Automatically hides the line when an item has no skills, stays compatible with older `#skill-<id>#` tags without duplicating skills, and includes updated setup guides in `lore-format/_example.yml`, default `lore-format` files, and `custom-skills/_example-skill.yml`.
* **MythicMobs Skill Support (`mythicmobskills` / `mmskills`):**
  * Call MythicMobs skills from RoyItems using `- mythicmobskills{skill=<id>}` or `- mmskills{s=<id>}` (with optional `power`, targeters, and automatic skill level forwarding via `royitems_level`).
  * **Optional Soft-Dependency:** Requires **MythicMobs 5.12.1+ / 5.14.0** if used; if MythicMobs is not installed, this effect is safely disabled with a single startup warning while all other skill effects continue working normally.
  * Automatically refreshes when MythicMobs reloads, prevents infinite loops between RoyItems and MythicMobs, and records MythicMobs skill damage on Training Dummies.

### 🚀 Improved & Fixed
* **Training Dummy DPS for Custom Skills & Multi-Player Isolation:**
  * Fixed Custom Skills damage being ignored or replaced by a melee hit on Training Dummies—ranged skills, rapid `repeat` hits, AoE, projectiles, lightning, explosions, `modifydamage`, and MythicMobs skills are now recorded accurately.
  * Upgraded DPS calculation to a per-player sliding window (configurable in `config.yml` under `training-dummy`: `dps-window-seconds`, `dps-min-duration-seconds`, and `session-reset-delay-seconds`) so first hits do not spike unrealistically, multiple players hitting the same Dummy never mix stats, and DPS decays/resets cleanly when combat stops.

---

## [2026.1.13] - 2026-11-29

### 🌟 Highlights
* **Standalone Custom Skills Engine:** Create custom RPG item skills directly inside `plugins/RoyItems/custom-skills/` without requiring MythicMobs—complete with triggers, mechanics, inline/block conditions, targeters, `#level#` math formulas, and `#skill-<id>#` dynamic lore placeholders.
* **Real-Entity Training Dummies:** Migrated Training Dummies (`/ri dummy spawn`) from client-side packet entities to real server entities (`LivingEntity` + `TextDisplay`) for native hit registration, full visibility, and zero dependency on PacketEvents or ProtocolLib.
* **Recursive Subfolder Scanning:** Organize both `custom-skills/` and `crafting-station/` configurations into unlimited nested subdirectories.

### ✨ Added
* **Custom Skills System (`custom-skills/`):**
  * Supports item-bound skills across all RoyItems item types (`SWORD`, `BOW`, `CROSSBOW`, `STAFF`, `TOOL`, `OFF_HAND`, `WING`, `ARMOR`, `TALISMAN`, `CONSUMABLE`, etc.) with automatic highest-level deduplication when multiple items share the same skill ID.
  * Includes item triggers (`onAttack`, `onDamaged`, `onRightClick`, `onShiftRightClick`, `onLeftClick`, `onShiftLeftClick`, `onConsume`, `onUse`, `onKill`, `onShoot`, `onEquip`, `onUnequip`, `onTimer`, and more), damage/healing/status/movement/projectile/visual/meta mechanics, caster/target/trigger & inline conditions, entity/location/meta targeters, and `#level#` formula evaluation.
  * Added `#skill-<id>#` lore placeholder and `skill-format` templates to render active skill names, levels, and descriptions in item lore.
* **Protected Reference File (`custom-skills/_example-skill.yml`):**
  * Automatically generated and integrity-verified on every server start, plugin enable, and `/ri reload` with complete, up-to-date documentation of all supported mechanics, triggers, conditions, targeters, placeholders, performance limits, and ready-to-copy examples.
* **Recursive Subfolder Loading:** Both `custom-skills/` and `crafting-station/` now scan nested subdirectories recursively with deterministic loading order, duplicate-ID warnings, symlink safety, and temp/hidden file filtering.

### 🚀 Improved & Changed
* **Real-Entity Training Dummy Architecture:**
  * Training Dummies now spawn as real, inert server `LivingEntity` + `TextDisplay` pairs tracked by `PersistentDataContainer` tags (`royitems:dummy_id`, `royitems:dummy_hologram`) with full Folia region-scheduler support.
  * Added scoped local spawn-bypass handling so dummies can spawn cleanly in protected regions or `doMobSpawning=false` worlds without modifying server GameRules or WorldGuard rules for other mobs.
  * Added multi-layer anti-removal protection (blocking AI, physics, combustion, targeting, portals, transformations, item pickups, death/damage drops, and interaction) plus chunk load/unload orphan cleanup.
  * Added rate-limited automatic self-healing (up to 3 respawns per 10 seconds, followed by a 30-second backoff) to recover automatically if an external `/kill` command or entity clearer removes a dummy.
* **Optional Packet Hooks:** PacketEvents and ProtocolLib are now used exclusively for Damage Heart Particle suppression and are no longer required for Training Dummies.

---

## [2026.1.12] - 2026-11-28

### 🌟 Highlights
* **Exact Lore Ordering & Cleanup on LiveUpdate:** Eliminates old `lore` and `lore-format` lines being pushed to the bottom of items after reloading configuration, ensuring LiveUpdated items match newly generated items line-for-line.
* **Zero-TPS-Spike Reload & Low-Player Throttling:** Eliminates sudden TPS drops (~14 TPS even with 2 players online) by moving configuration I/O and YAML parsing off the main thread, fixing scheduler timer leaks, caching EcoEnchants reflection data, and enforcing strict per-slot tick budgets.

---

### 🐛 Fixed
* **Lore Line Ordering & Leftover Old Lines (`LiveUpdateService`, `DynamicLoreEngine`, `ItemPDCManager`, `ItemBuilder`, `GemSocketManager`):**
  * Added `royitems:managed_lore` PDC tracking across item creation, LiveUpdate, enchantment synchronization, set lore synchronization, and gem socketing so RoyItems accurately distinguishes plugin-managed lines from external custom lines.
  * When `live-update.preserve.lore` is `false` (default), legacy items without `royitems:managed_lore` now rebuild lore cleanly from the active `ItemDefinition` and `LoreFormat` (removing outdated/edited lines), while tracked items (`2026.1.12+`) continue preserving genuine third-party lore lines without dragging old `lore`, `lore-format`, `#expired#`, `#set#`, or `#stats#` lines to the bottom.
  * Passed the live `Player` context into LiveUpdate builds for set items so dynamic `#set#` (`#pieces#`) and PlaceholderAPI placeholders match `StatManager` output.
* **Dummy Scheduler Leak on Reload (`DummyManager`):** Stored and cancelled both the 1-tick projectile tracker and 3-tick dummy rotation/hologram global timers inside `cleanup()`, preventing duplicate background tasks from accumulating after consecutive `/ri reload` commands.

---

### ⚡ Improved
* **Async Reload Pipeline (`RoyItems`, `ItemConfigManager`, `DynamicLoreEngine`, `MessageManager`, `ItemTierManager`, `ItemSetManager`, `CraftingStationManager`, `TierDropGlowListener`):**
  * Moved synchronous disk I/O and SnakeYAML parsing during `/ri reload` onto an async preparation phase guarded by `activeReloadGeneration`, swapping parsed registries cleanly onto the Global thread.
  * Eliminated redundant 7-file language migrations in `MessageManager` after `ConfigMigrator.migrateAll()`, skipped unnecessary disk overwrites of `lore-format/_example.yml` when unchanged, skipped `CraftServer.syncCommands()` when Crafting Station aliases have not changed, and made ground-item tier glow scans region-safe for Folia.
* **LiveUpdate & Text Processing Performance (`LiveUpdateService`, `LiveUpdateConfig`, `EcoEnchantsHook`, `TextUtility`, `StatManager`):**
  * Replaced full-item template builds on unchanged-item O(1) skips with lightweight `BaseSignature` (`Material` + display name) verification.
  * Implemented cursor-based per-slot throttling (`PlayerUpdateCursor`) across inventory, armor, off-hand, and ender chest so `live-update.performance.max-items-per-tick` is strictly respected mid-player on Bukkit/Spigot/Paper/Purpur/Folia/Leaf.
  * Cached `EcoEnchantsHook.getAllCandidates()` and pre-stripped display names, added a fast regex path to `TextUtility.stripColor()`, checked O(1) sets before enchantment pattern scans in `mergeCustomLore()`, and reduced `StatManager` slot inspections to single-`ItemMeta` reads.
  * **Default Config Note:** Updated default `live-update.performance.max-items-per-tick` in newly generated `config.yml` files from `40` to `20` (`max-players-per-tick: 5`, `tick-interval: 1`) without overwriting existing server administrator settings.

---

## [2026.1.11] - 2026-11-25

### 🌟 Highlights
* **High-Performance Batched LiveUpdate:** Eliminates reload-induced TPS drops on large servers by spreading updates across ticks, skipping unchanged items in O(1), caching base templates, and minimizing `ItemMeta` cloning.
* **MythicMobs MMORPG Defense Fix:** Ensures MythicMobs attacks trigger RoyItems' MMORPG Defense armor mitigation identically to Vanilla mobs without double-mitigation.
* **Safe Crafting Station Shutdown on Reload / PlugmanX:** Automatically closes open Crafting Station GUIs, refunds placed input items, cancels active crafting tasks, and notifies players cleanly when reloading configuration or disabling the plugin.

---

### ⚡ Improved
* **LiveUpdate Engine (`LiveUpdateService`, `LiveUpdateConfig`, `ItemPDCManager`, `PlatformScheduler`):**
  * Added configurable tick budgets in `config.yml` under `live-update.performance` (`max-players-per-tick: 5`, `max-items-per-tick: 40`, `tick-interval: 1`) with automatic EnderChest tick splitting when budgets fill.
  * Added `royitems:item_sync_hash` O(1) skip for unchanged non-expiring items, single-snapshot `ItemMeta` PDC reads, cached base templates (`CachedTemplate`), targeted slot updates (`setItem`), and generation-based cancellation for consecutive reloads, PlugmanX disable, and Folia region threads.

---

### 🐛 Fixed
* **MythicMobs Defense Mitigation:** Fixed MMORPG Defense armor mitigation being bypassed on damage from MythicMobs entities.
* **Crafting Station Reload & Unload Safety:** Prevented item loss, duplication, or stale GUI interactions during `/ri reload` and PlugmanX reload/disable via safe GUI teardown and localized `station-closed-reload` notifications across all 7 supported languages.

---

## [2026.1.10] - 2026-11-24

### 🌟 Highlights
* **Smithing Table Corruption Protection:** Completely prevents players from corrupting RoyItems via Netherite upgrades or Armor Trims in Smithing Tables, eliminating PDC data loss and vanilla-ization.
* **Grindstone Disenchanting Protection:** Prevents stripping pre-configured enchantments from RoyItems and blocks combining items that would erase custom metadata, completely neutralizing EXP exploitation.
* **Advanced Extraction Protection (`remove-enchants`):** Limits CONSUMABLE enchantment removal strictly to player/admin-added enchantments, providing absolute protection for pre-configured default enchantments and the `glow: true` glint effect.
* **Flexible Downgrade Configuration (Option 3):** Server administrators can configure whether upgraded default enchantments are locked completely (default) or can be downgraded back to their default tier with configurable book return levels.

---

### ➕ Added
* **Smithing Table Security (`ItemProtectionListener`):**
  * Blocks placing, shift-clicking, number-key swapping, or dragging RoyItems into Smithing Table input slots.
  * Clears result slot (`setResult(null)`) on `PrepareSmithingEvent` with `EventPriority.HIGHEST`.
  * Configurable toggle `smithing-table.prevent-corrupt: true` and localized message `smithing-table-blocked`.
* **Grindstone Disenchanting Security:**
  * Checks pre-configured enchantments via `ItemDefinition.getEnchantments()` at runtime.
  * Blocks result pickup with 0 EXP awarded (`EventPriority.HIGHEST`).
  * Blocks combining two items if either item is a RoyItem to prevent PDC wipe.
  * Configurable toggle `grindstone.prevent-disenchant-configured: true` and localized message `grindstone-disenchant-blocked`.
* **CONSUMABLE Remove-Enchants Default Enchantment Protection:**
  * Live dynamic resolution from `ItemRegistry` ensuring real-time accuracy upon `/royitems reload`.
  * Whitelist and empty removable enchantment check prevents opening the GUI when an item only possesses default enchantments.
  * Auto-cancellation of drag-and-drop interaction with inventory synchronization (`player.updateInventory()`), preventing dupe exploits and consumable consumption.
  * Configurable extraction section in `config.yml`: `protect-default-enchantments`, `allow-downgrade-to-default`, and `downgrade-book-level`.
  * Added 4 new message keys across all 7 supported language files (`en-US`, `vi-VN`, `de-DE`, `es-ES`, `ja-JP`, `ko-KR`, `ru-RU`).

---

### ⚡ Improved
* **Cosmetic Glow Preservation:**
  * Automated filtering of dummy glow enchantments (`LUCK_OF_THE_SEA 1`) from the extraction candidate list.
  * Guaranteed persistence of `glow: true` glint override across extraction, lore synchronization, and item resets.
* **Server Performance & Safe Reloads:**
  * Full thread safety on Paper, Purpur, Folia, and Leaf region threads.
  * Clean reload lifecycle hook in `ExtractionManager.loadConfig()`.

---

## [2026.1.9] - 2026-11-23

### 🌟 Highlights
* **Advanced Shift-Click Mass Crafting:** Eliminated the artificial 64-item cap per shift-click craft operation in Crafting Stations. Players can now craft the exact maximum quantity supported by their raw materials and available inventory space in a single click (yielding hundreds or thousands of items across multiple stacks).
* **Zero-Drop Guarantee & Inventory Pre-Checks:** Integrated high-speed inventory capacity simulation preventing item spills on the ground. If inventory space is completely full, crafting halts safely with an instant localized message without consuming any ingredients.
* **Real-Time Dynamic Enchantment Lore Synchronization:** The `#enchantments#` placeholder now automatically updates lore in real time whenever enchantments are added or altered via Anvils, Enchanting Tables, Drag & Drop books, Admin commands, or Plugin APIs.
* **Enchantment Extraction System (`CONSUMABLE`):** Introduced a drag-and-drop enchantment extractor mechanic. Players can extract single Vanilla or EcoEnchants enchantments off gear into functional Enchanted Books through an interactive GUI with configurable success rates and item whitelists.
* **EcoEnchants Voucher Rewards & Gacha Integration:** Upgraded `type: VOUCHER` to award randomized EcoEnchants books filtered by Rarity or Type ID, with dynamic level boundaries and animated gacha roll effects.

---

### ➕ Added
* **Shift-Click Mass Crafting Engine:**
  * Sub-millisecond pre-calculation (`SimulatedSlot`) that accurately calculates open inventory slots, partial stack merges, and maximum item stack sizes.
  * Multi-stack item generation directly into player inventory without dropping surplus items onto the ground.
  * Added `craft-failed-inventory-full` message across all 7 supported language files (`en-US`, `vi-VN`, `zh-CN`, `es-ES`, `ru-RU`, `ja-JP`, `ko-KR`).
  * Automatic ingredient pulling from both Player Inventory and **ExtraStorage** with full atomic transaction rollback safety.
* **Consumable Enchantment Extraction:**
  * Enabled `remove-enchants` feature for `type: CONSUMABLE` items.
  * Drag-and-drop activation on equipment opens an interactive, responsive extraction GUI.
  * Each enchantment is rendered as an interactive book with Roman numeral tiers, localized names, and rarity indicators.
  * Configurable `success-chance`, `book-return-chance`, and `consume-on-failure`.
  * Configurable `item-whitelist` (e.g. `SWORD`, `AXE`, `BOW`, `HELMET`, `CHESTPLATE`, etc.) preventing unauthorized item extraction.
* **EcoEnchants Voucher Rewards:**
  * Support for `ecoenchants.rarity` and `ecoenchants.type` in voucher reward definitions.
  * Customizable `min-level` and `max-level` parameters with automatic verification against EcoEnchants registration limits.
  * Creates fully authentic enchanted books with EcoEnchants PDC metadata and formatted lore.
* **Dynamic Language Configuration Migration:**
  * Intelligent configuration migration engine that scans disk language files on startup or reload.
  * Automatically injects missing localization keys from new plugin versions while preserving existing comments, indentation, and custom admin translations.

---

### ⚡ Improved
* **Authoritative Enchantment Lore Updating:**
  * Rebuilt `#enchantments#` processor to immediately reflect enchantment changes across Anvils, Enchanting Tables, command upgrades, and external plugins.
  * Implemented an internal glow-filter (`getEffectiveEnchantments`) that hides synthetic glowing enchantments (e.g. `LUCK_OF_THE_SEA` with hidden flags) from visible lore lines.
  * Real-time sync on hand-switch, inventory interaction, and item repair.
* **Crafting Station Performance:**
  * Shift-click calculations execute in memory with integer simulation, incurring zero garbage collection pressure or TPS impact even during massive thousand-item crafts.
  * Unified storage deduction ensures player inventory items are exhausted before consuming remote ExtraStorage items.

---

### 🐛 Bug Fixes
* **Fixed Shift-Click 64-Item Crafting Ceiling:** Removed the hardcoded single-stack ceiling that prevented players with ample inventory space from mass-crafting items.
* **Fixed Static Enchantment Lore Desync:** Resolved an issue where combining books in an Anvil or enchanting items in an Enchanting Table left custom `#enchantments#` lore unrefreshed until a full server reload.
* **Fixed Glowing Enchantment Pollution:** Filtered internal cosmetic glow enchantments from generating phantom enchantment lines in custom item lore.
* **Fixed Ground Item Spills in Crafting Stations:** Prevented overflow items from dropping on the ground when crafting large amounts with limited inventory space.

---

### 🔌 Compatibility
* **Minecraft / Server Software:** Paper, Purpur, Folia, Leaf, and Spigot 1.21.4+ (Java 21+).
* **Soft Dependencies:** EcoEnchants, ExtraStorage, AdvancedOreGen, MythicMobs 5.x, MMOCore, AuraSkills, Vault, PlaceholderAPI, WorldGuard, Nexo, ItemsAdder, Oraxen, and Citizens/FancyNpcs/PhoenixNPCs.

---

## [2026.1.8] - 2026-11-15

### 🐛 Bug Fixes
* **Fixed Ghost Blocks in AdvancedOreGen Mine Radius:** Completely eliminated invisible/ghost blocks appearing after using `mine-radius` tools on cobblestone and ore generators. Mined generator blocks now regenerate immediately with authoritative client-server block synchronization and a 1-tick verification pass.
* **Fixed Voucher Air Right-Click:** Resolved an issue where `type: VOUCHER` items could only be redeemed when right-clicking a block. Vouchers can now be freely used in both mid-air and on blocks using either the Main Hand or Off Hand.
* **Fixed Client Inventory Sync on Voucher Consumption:** Player hand stacks now decrement and synchronize with the server immediately upon voucher use, preventing ghost items from visually remaining in inventory.
* **Prevented Mining Race Conditions & Item Duplication:** Added concurrent block-locking during multi-block mining passes, preventing multiple players from exploiting overlapping radius breaks or causing fluid flow desyncs.

### ⚡ Improvements
* **Real-Time Multi-Client Block Updates:** Broadcasts authoritative block changes to all nearby tracking players within 48 blocks whenever wide-area mining modifies block states.
* **Folia & Leaf Multi-Threading Safety:** Hardened region boundary checks and chunk loading validations to guarantee zero asynchronous block access or server stalls across Paper, Purpur, Folia, and Leaf.
* **Expanded bStats Telemetry:** Added custom metrics tracking for all 15 active server integrations, including PhoenixNPCs, ExtraStorage, LuckPerms, and Economy providers.

### 🔌 Integrations
* **PhoenixNPCs Support:** Fully integrated with PhoenixNPCs, allowing players to open custom Crafting Stations by interacting with configured NPC IDs (alongside Citizens and FancyNPCs).
* **Hardened AdvancedOreGen Hook:** Optimized generator recognition and direct in-place block replacement to preserve water and lava mechanics during continuous generator mining.

---

## [2026.1.7] - 2026-11-11

### ✨ New Features
* **Animated Title Gacha for Vouchers:** Random currency vouchers now trigger an exciting rolling title animation with dynamic sounds and fireworks upon opening.
* **Multi-Economy Voucher Support:** Vouchers now seamlessly grant Vault money, PlayerPoints, and custom server economy currencies alongside custom console and player commands.
* **Permission-Based Player Stats:** Server owners can grant permanent or temporary stat bonuses (such as extra health, damage, or speed) directly through permissions without requiring players to hold or wear items.
* **Dynamic Item Set Lore:** Armor set items now automatically switch between active and inactive set bonus descriptions in real-time as pieces are equipped or unequipped.
* **Custom Currency Display:** Full control over friendly currency names, symbols, and number formatting to keep technical IDs hidden from players.

### ⚡ Improvements
* **Reliable Voucher Commands:** Vouchers now execute multiple commands in sequence as either the server console or the player with full placeholder support.
* **Safe Voucher Transactions:** Protected voucher redemption with anti-spam safeguards and automatic item protection so players never lose rewards if a transaction fails.
* **Set Bonus Equip Notifications:** Optional chat messages inform players whenever they activate or lose an item set bonus.
* **Instant Stat Recalculations:** Player stats granted via permissions update instantly upon rank changes, player logins, and configuration reloads.

### 🐛 Bug Fixes
* **Fixed Voucher Commands Not Running:** Resolved an issue where commands configured on voucher items were not executed when redeemed.
* **Fixed Storage Sync in Crafting Stations:** Fixed an issue where crafting stations showed zero ingredients from player storage after a server restart until reloaded.
* **Fixed Item Duplication on Fast Voucher Clicks:** Prevented players from rapidly clicking vouchers during opening animations to avoid duplicate reward payouts.

---

## [2026.1.6] - 2026-11-05

### 🌟 Highlights
* **Mine Radius & Zero-Lag ExtraStorage Mining:** Added `mine-radius` stat supporting configurable 2D horizontal mining areas (3×3, 5×5, 7×7, 9×9, 11×11+), batching and depositing mined drops directly into ExtraStorage without entity drop lag.
* **AdvancedOreGen In-Place Regeneration:** Mined generator blocks between water, lava, and fences are directly regenerated in-place using AdvancedOreGen's generation pipeline, preventing liquid flow disruption and generator breakage.
* **EcoEnchants & Dynamic Enchantments:** Native support for Vanilla and EcoEnchants enchantments inside `#enchantments#` lore placeholders with real-time anvil synchronization and customizable formatting.
* **Anvil Rename Protection:** Built-in anvil protection blocks unauthorized item renaming while safely preserving repairing, combining, and enchanting operations.
* **MythicMobs Skill Defense Mitigation:** MMORPG Defense formula now intercepts and mitigates incoming MythicMobs Skill Mechanic damage with zero double-mitigation.
* **Fine-Grained LiveUpdate Preservation:** Admins can now configure exactly which item properties (gems, durability, custom lore, enchantments, tiers, PDC) are preserved or synchronized on reload.

---

### ➕ Added
* **Mine Radius System (`mine-radius`):**
  * New `mine-radius` stat supporting expandable horizontal tiers: Tier 1 (3×3), Tier 2 (5×5), Tier 3 (7×7), Tier 4 (9×9), Tier 5 (11×11), and beyond.
  * Strict horizontal 2D plane mining ($Y = Y_0$) — never digs into ceilings or floors.
  * Full configuration in `config.yml`: `allowed-blocks`, `allowed-tools`, `activation-chance`, `cooldown-ms`, and `limits`.
  * `#mine-radius#` placeholder in `lore-format` with customizable area formatting (`%area%`, `%radius%`, e.g. `3×3`, `5×5`).
  * Ingame GUI Editor integration: slot 31 on Page 2 with interactive chat prompt.
  * Direct **ExtraStorage** batch integration: automatically deposits all mined drops directly into player storage, eliminating ground item entities and TPS drops.
* **AdvancedOreGen Soft-Hook Integration:**
  * Detects SkyBlock generator blocks (fence-water, cobble, basalt) and triggers in-place regeneration via AdvancedOreGen without converting blocks to AIR.
  * Keeps water/fence generator setups fully functional during continuous 24/24 mining.
* **EcoEnchants Integration:**
  * Full integration with modern EcoEnchants via reflection-safe hook.
  * Automatically resolves EcoEnchants custom enchantments, localized names, tier styling, and formatting in `#enchantments#`.
* **Anvil Rename Protection:**
  * Added `anvil.prevent-rename` in `config.yml` (default `true`) and per-item override `prevent-anvil-rename`.
  * Blocks unauthorized renaming in Anvils while allowing repairs and enchantments.
* **Fine-Grained LiveUpdate Preservation:**
  * Independent preservation toggles for `enchantments`, `gems`, `durability`, `display-name`, `lore`, `tier`, `custom-model-data`, `pdc`, and `attributes`.

---

### ⚡ Improved
* **MythicMobs Skill Damage Mitigation:**
  * Intercepts `MythicDamageEvent` from MythicMobs skill mechanics and applies RoyItems defense formulas.
  * Deduplication guards prevent double-mitigation between skill events and entity damage events.
* **Dynamic Lore Performance:**
  * Smart line pruning and batch enchantment formatting with hide-vanilla-tooltip option.
* **Server Performance & Folia Safety:**
  * Regionized scheduler thread verification (`Bukkit.isOwnedByCurrentRegion`) ensures complete multi-threaded safety on Folia servers.

---

### 🐛 Fixed
* **Fixed AdvancedOreGen Generator Block Freezing:**
  * Resolved an issue where Mine Radius set generator blocks to `Material.AIR, false`, freezing fluid updates and permanently disabling water/fence ore generators.
* **Fixed Anvil Rename Bypasses:**
  * Prevented bypasses via color codes, unicode, or shift-clicking output slots.
* **Fixed Vanilla Enchantment Tooltip Clutter:**
  * Automatically hides default vanilla grey enchantments when `#enchantments#` is configured, preventing duplicated lore lines.

---

### 🔌 Compatibility
* **Minecraft / Server Software:** Paper, Purpur, Spigot, and Folia 1.21.4+ (Java 21+).
* **Soft Dependencies:** Verified and tested with AdvancedOreGen, EcoEnchants, ExtraStorage, MythicMobs 5.x, MMOCore, AuraSkills, Vault, PlaceholderAPI, WorldGuard, Nexo, ItemsAdder, Oraxen, and Citizens/FancyNpcs.

---

## [2026.1.5] - 2026-11-03

### 🌟 Highlights
* **ExtraStorage Crafting Integration:** Crafting Stations now seamlessly pull ingredients from both the player's Inventory and **ExtraStorage**, prioritizing inventory first with atomic transaction safety.
* **Upgraded Dynamic Recipe Lore:** Real-time `%storage_have%` and unified `%have%` placeholders display live material counts in crafting menus.
* **MMORPG DPS & Dummy Damage Overhaul:** Completely solved packet-entity cooldown resets, fixed the 10x damage drop, and introduced MMORPG-standard combat duration DPS metering.

---

### ✨ New Features & Enhancements

* **ExtraStorage Native Integration:**
  * Crafting Stations automatically detect ingredients stored inside player's **ExtraStorage** alongside their regular inventory.
  * **Inventory-First Consumption:** When crafting, items are deducted from the player's inventory first; only the remaining shortage is taken from ExtraStorage.
  * **Atomic Transaction Safety:** Strictly validates all recipe ingredients prior to consumption to eliminate any risk of item duplication, item loss, or partial deduction if storage transactions fail.
  * **Seamless Fallback:** When ExtraStorage is not installed or disabled, crafting stations automatically fallback to standard player inventory.

* **Enhanced Dynamic Lore Placeholders:**
  * `%have%`: Displays the total combined quantity of the ingredient across **Inventory + ExtraStorage**.
  * `%storage_have%`: Displays the exact quantity available in **ExtraStorage**.
  * `%inv_have%`: Displays the quantity present directly in the player's **Inventory**.
  * Dynamic recipe lore updates immediately in real-time without caching lag or performance overhead.

* **MMORPG DPS Metering & Dummy Damage Accuracy:**
  * **True Combat Duration DPS:** DPS calculation now follows MMORPG standards, measuring the exact combat interval between the first strike and the last blow. When combat ends, the final DPS score remains frozen during the reset countdown so players can accurately inspect their combat output.
  * **True Cooldown Reconstruction:** Solved Paper's arm-swing packet ticker reset on packet entities by computing authentic weapon cooldown using `generic.attack_speed` and physical elapsed intervals. Full swings reliably deal 100% full attack damage with enchantments and jump crits.
  * **Unified Outgoing Damage:** Base attack power now references the player's full `generic.attack_damage` attribute, incorporating vanilla material damage, RoyItems stats, potion effects, and third-party buffs.
  * **`DummyDamageEvent` API:** Fired whenever a player damages a training dummy, allowing third-party plugins to inspect, scale, or cancel dummy strikes cleanly.
  * **Projectile Deduplication & State Validation:** Dead, spectator, or out-of-range players cannot damage dummies, and projectile metadata safeguards prevent duplicate hits from arrows or thrown tridents.

---

### 🐛 Bug Fixes

* **Fixed 10x Damage Reduction on Training Dummies:** Fixed a critical bug where attacking a packet dummy triggered client arm-swing packets that reset Paper's attack ticker to 0, causing `getAttackCooldown()` to report 0.04 and cutting damage output by 10x.
* **Fixed Double DPS on First Hit:** Fixed an issue where the first strike on a dummy was divided by 0.5s, displaying double the actual DPS. First strikes now correctly report the hit damage.
* **Fixed Projectile Collision Double Hits:** Resolved an edge-case where arrows landing near a dummy could trigger both the continuous raytrace ticker and the projectile hit fallback simultaneously.

---

## [2026.1.4] - 2026-11-01

### 🌟 Highlights
* **Crafting Station GUI Engine:** Create unlimited custom workstations and forges with multi-currency recipes, client-language translation, and NPC support.
* **Packet-Based Training Dummy System:** Test weapon damage and DPS with client-side packet entities and live Text Display holograms—zero tick overhead on your server!
* **Combat & Attribute Accuracy Overhaul:** Suppressed vanilla material attribute drift and eliminated double-counting bugs on attack damage.

---

### ✨ New Features & Enhancements

* **Modular Crafting Stations (`crafting-station/<station_id>.yml`):**
  * Create unlimited crafting stations with customizable GUI sizes (9 to 54 slots).
  * Menu titles fully support MiniMessage, Hex colors, and PlaceholderAPI.
  * Define custom command shortcuts with dynamic tab-completion that register automatically upon config reload.
  * Native NPC binding: Right-click NPCs from **FancyNpcs** or **Citizens** to open designated stations instantly.
  * Decorative background items supporting slot ranges (e.g. `1-9`), clickable actions (`[player]`, `[console]`, `[sound]`), and textures from Vanilla, Nexo, ItemsAdder, Oraxen, HeadDatabase, and custom Base64 heads.
  * Multi-currency & multi-item recipe inputs and outputs:
    * RoyItems custom items (`royitems[...]`)
    * Vanilla materials (`vanilla[...]`)
    * Vault economy (`money=X`)
    * Experience points (`exp=X`)
    * PlayerPoints (`point=X`)
    * ExcellentEconomy currencies (`excellenteconomy:<id>=X`)
  * Dynamic client-side language translation: Vanilla item names in recipes and lore adapt to each player's Minecraft client language setting.

* **Packet-Based Training Dummies & DPS Holograms:**
  * Spawn packet-based dummies anywhere with `/ri dummy spawn <dummy_id> [mob_type]`.
  * Runs 100% client-side via PacketEvents / ProtocolLib with zero impact on server main thread or TPS.
  * Immune to `/kill @e`, clear-lag plugins, entity purges, and world mob sweeps.
  * WorldGuard bypass: Dummies spawn and register hits seamlessly inside protected regions, spawns, and PvP-disabled zones.
  * **Comprehensive Outgoing Damage Engine:** Accurately recognizes the player's true final output damage when attacking the dummy, accounting for weapon attack cooldown, enchantments (Sharpness, Smite on undead, Bane of Arthropods, Impaling), Strength and Weakness potion effects, vanilla jump critical hits, Mace fall-distance smash attacks, and RoyItems RPG stats.
  * **Real-Time Projectile Hit Detection:** Full support for ranged combat against dummies! Arrows shot from Bows/Crossbows and thrown Tridents are tracked in real time, detecting mid-air collisions with the dummy and calculating projectile velocity, Power/Impaling enchantments, and arrow stats.
  * **Removed Right-Click Attacks:** Right-clicking dummies is completely blocked from registering attacks. Damage is exclusively triggered by legitimate melee strikes and projectile hits.
  * Text Display Holograms: Track and display real-time **DPS**, **Total Damage**, **Last Hit**, and **Hit Count** with MiniMessage and color gradients.
  * Per-dummy YAML configuration in `plugins/RoyItems/dummy/<dummy_id>.yml` for idle/combat lines, billboard angles, shadows, and background colors.
  * Safe hot-reload: No ghost entities or detached holograms when reloading via `/ri reload` or PlugmanX.

* **Attribute Isolation & Precision:**
  * Default vanilla armor and weapon attributes (inherent armor points on armor and damage on swords) are now cleanly suppressed, ensuring players only receive stats explicitly configured in RoyItems.
  * Clean number formatting on dummy holograms: whole numbers display cleanly (e.g. `6` instead of `6.0`), while decimals display with one decimal place (e.g. `6.5`).

---

### 🐛 Bug Fixes

* **Fixed Attack Damage Double-Counting:** Fixed an issue where attacking a training dummy with a weapon having `attack-damage: 6` displayed `13` damage due to the flat modifier being counted both in the player's attribute instance and the stat calculator. Weapons now deal and display exactly their configured damage.
* **Fixed Crafted Item Stacking:** Fixed an issue where items crafted from stations could not stack together due to subtle NBT divergence. Crafted outputs now stack properly.
* **Fixed Max-Health Stat Application:** Resolved an issue where the `max-health` attribute was not properly adding health when items were equipped in certain armor slots or hand slots.
* **Fixed Client Disconnect on Packet Dummy Spawn:** Resolved a client protocol error on modern Minecraft versions by synchronizing Text Display packet metadata indices to modern 1.20+/1.21+ standards.

---

### 📋 New Commands & Permissions

| Command | Permission | Description |
| :--- | :--- | :--- |
| `/ri station open <station_id> [player]` | `royitems.command.station.open` | Opens a crafting station GUI directly |
| `/ri station list` or `/ri stations` | `royitems.command.station.list` | Opens the global Crafting Stations list menu |
| `/ri dummy spawn <dummy_id> [mob_type]` | `royitems.command.dummy` | Spawns a packet-based training dummy centered at target block |
| `/ri dummy despawn <dummy_id\|all>` | `royitems.command.dummy` | Despawns a specific training dummy or all active dummies |
