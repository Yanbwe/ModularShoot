# Changelog

## [0.4.0] - 2026-12-25

### Breaking Changes

- **The public API now uses explicit results and read-only views**: installing, uninstalling, locking, reading or writing state, and creating items return results with error codes instead of mixing booleans, nullable values, or silent failure. Queries return immutable views, and extension registrations return handles that can be unregistered. Migration: depend on this version's public API source set directly and handle each error code.
- **Registration and installation rules are stricter**: item bindings must be made after item registration completes, and invalid items or bindings to missing definitions fail immediately. Installation errors now distinguish "no matching slot type" from "all slots full". Migration: stop relying on bindings always succeeding or on a generic installation failure message.
- **Extension contracts changed**: shoot predicates return whether the shot is allowed, a denial reason, and actions that run only after a successful shot. Bullet snapshots are immutable, so mutating the original object after submission no longer affects bullets already fired. Third-party bullet sync data uses stable namespaced IDs, and unknown data is skipped without affecting other segments. Migration: move global side effects out of predicates into post-shot actions, reuse snapshots under the new ownership rules, and register stable IDs for extension data.
- **Namespaces are preserved as written**: bare keys in gun, plugin, shooter, variant, state, and attribute references still default to `modularshoot:`, while explicit namespaces, including `minecraft:`, are kept as-is. Migration: datapacks that relied on `minecraft:` being rewritten to `modularshoot:` must use bare keys or `modularshoot:` instead.
- **Network protocol upgraded to 5**: 0.3.x and 0.4.0 clients and servers must upgrade together and cannot connect to each other.

### Added

- **Unified definition sources and lifecycle**: datapacks, the Java API, and dynamic providers share one set of resolution, priority, and enumeration rules. Definitions can be registered, refreshed, or unregistered with immediate cache invalidation, and source conflicts or unknown references appear in validation reports.
- **More complete developer APIs**: read-only queries for guns, plugins, traits, sounds, attribute values, and player state, plus tooltip sections that can be registered and unregistered.
- **Layered gun and plugin tooltips**: by default only core values and a compact plugin bar are shown. Hold Shift for all attributes, traits, and plugin details; Ctrl for all attributes; Alt for traits and brief descriptions. With a player context the final attribute values are shown; item previews and similar contexts show base values with a note. Long plugin descriptions fold, and their expanded view matches the plugin item tooltip.
- **Clearer player commands and feedback**: new `list guns`, `list plugins`, argument-less help, completion for guns, plugins, and slot types, plus operator commands to uninstall and lock plugins. Installation, uninstallation, locking, validation, and offhand restrictions all give translatable explanations.
- **Hit feedback and example content**: hits play the gun's configured sound (including piercing hits). The examples provide 3 guns, 17 plugins, 4 slot types, and 20 creative-tab entries; the action-key demo reports the gun name and installed plugin count.

### Changed

- **More predictable shooting**: success events, success effects, and extension actions run only after a shot is actually fired. A denied predicate, cancelled event, or fully rejected projectile batch no longer leaves a stale cooldown or side effects. Action-key requests have a minimum interval, 2 ticks by default and configurable.
- **Configurable bullet budgets and lifetime**: by default a dimension holds at most 4096 active bullets, one player owns at most 512 across all dimensions on the server, and a bullet lives at most 1200 ticks. Shots over a limit are rejected with a clear error, and logout or dimension unload reclaims the relevant bullets. Large-range bullet queries use a spatial grid for lower overhead at high bullet counts.
- **Extension failures are isolated**: an exception from a third-party effect, predicate, attribute reader, trait hook, or tooltip section is logged and only that item is skipped; everything else keeps running. Repeated high-frequency errors are summarized per time window to avoid log spam.
- **More resilient datapack loading and diagnostics**: one bad file or field no longer prevents other valid definitions from loading. Field-level problems point to the exact JSON path, and `/modularshoot validate` reports actual errors with file locations. Load summaries count only successful entries as loaded.
- **Gun attributes refresh on demand**: a gun taken from a chest, shulker box, dropped item, or offline inventory refreshes against current definitions on its next equip, pickup, shot, login, or tooltip view instead of keeping stale values.
- **Safer fire-rate math and validation**: extremely low fire rates no longer overflow into rapid fire, and zero, negative, non-numeric, or infinite fire rates are rejected at load time.

### Fixed

- Fixed validation warnings pointing at the wrong modifier index when an illegal modifier appeared earlier; they now point to the actual position in the original JSON.
- Fixed tooltips showing traits that a gun never declared.
- Fixed corrupted or malicious bullet extension payloads being able to read out of bounds or discard later valid data; successfully decoded segments are kept and damaged parts are skipped.
- Fixed several example plugin descriptions that disagreed with their real effects, including the guard plugin's spread reduction and the numerical and probability notes for shield, fire, and ice plugins.
- Fixed guns in online players' inventories refreshing their stats repeatedly after `/reload`; reloaded stats are now computed once and synchronized normally.

## [0.3.1] - 2026-08-27

### Added

- Gun definitions can choose whether attributes mount on the item or on the player; player-mounted guns no longer carry item attribute modifier components.
- Player-side tooltip attribute bars read the holder's final values; without a holder they show base values with a note that the holder is authoritative.

## [0.3.0] - 2026-08-26

### Breaking Changes

- Network protocol upgraded to 4: bullet positions, stat snapshots, and third-party extension data use new formats. 0.3.0 is not interoperable with older clients or servers; both sides must upgrade together.
- Gun ID and state queries consistently return nullable result types instead of null references.
- The pre-install event carries the framework-selected slot type and lets listeners supply custom cancellation reasons.

### Added

- Plugins can be registered through the Java API or dynamic providers, enabling loot-driven or runtime-generated plugin definitions.
- Third parties can attach custom sync data to each bullet and read it from client-side render objects.
- Bullet sync distance bands, per-band update intervals, and the full-sync interval can be tuned in the common config.
- Installation distinguishes a missing plugin definition from other failures.
- Developer documentation lists all registration, event, and hook entry points.

### Changed

- Trait hooks dispatch only to bullets carrying that trait, making the contract clearer and reducing overhead with many bullets.
- Registering the same shoot predicate or effect twice no longer stacks it; outline color registration can be called from any thread.
- Batch uninstall refreshes attributes once at the end of the batch; rebinding an item cleans up its old index.
- Item binding indexes share one implementation, and render texture cache keys are reused across frames to avoid repeated hashing.

### Fixed

- Fixed ammo damage-type presets written through state not taking effect, cleared state leaving stale client values, corrupted state breaking tooltips or rendering, and floating-point state defaults being read as zero.
- Fixed bullet position drift and first-frame jumps at far coordinates, and damaged or malicious sync packets triggering excessive memory allocation.
- Fixed several consistency issues in state default parsing, item binding, and tooltip descriptions.

## [0.2.0] - 2026-08-14

### Breaking Changes

- Removed 5 deprecated public uninstall and lock overloads; use the recommended entry points that refresh attributes or the corresponding services.
- Removed the standalone bullet-manager fire entry point; fire standalone bullets through the public API.
- Network protocol upgraded to 3: 0.2.0 is not interoperable with older clients or servers; both sides must upgrade together.

### Performance

- Definition queries, state access, and tooltips gained caches or short paths for faster frequent operations.
- Bullet sync gained a spatial index, quantized positions, distance-based throttling, and compression for lower bandwidth and overhead with many players and bullets.
- Dynamic textures, lazy outline generation, and render-object reuse cut per-frame work; hit and shoot-animation broadcasts are merged per tick.
- Datapack reload reuses shared snapshots and modifier caches, reducing stalls on large packs.

### Architecture

- The public API depends only downward, client network handling moved to the client side, and common code no longer references client classes.
- Bullet storage, creation, sync marking, and fire-rate math are separated by responsibility for easier maintenance and extension.

### Robustness

- No-handler short circuits, rate-limited error logs, defensive packet decoding, state-clear short circuits, and cache lifecycle cleanup reduce errors and resource leaks.

## [0.1.7] - 2026-08-14

### Added

- Plugin installation can prefer a slot type and install directly into it when matched, falling back automatically when unmatched or full.
- A new effective-slots query reports each type's capacity including plugin-added slots.

## [0.1.6] - 2026-08-13

### Performance

- Item identification and binding queries are cached, reducing inventory-scan and per-tick costs on multiplayer servers.
- Duplicate state writes are skipped, bullet sync entries are smaller, variant pools are built once per shot, and batch uninstall recomputes attributes once.
- Dynamic texture cache compares key values, avoiding unnecessary recomposition after reloads or resource refreshes; render-time temporary allocations were reduced.

### Fixed

- Switching dimensions immediately resets bullet sync, so bullets no longer briefly disappear.
- Resource reload clears overlay caches together, so plugin visuals no longer stay stale.
- When several Java API registrations bind the same item, the effective binding is chosen by a deterministic rule.
- Non-entity hit packets are encoded more efficiently; shoot and plugin-install sounds follow moving players at high speed instead of cutting out early.

## [0.1.5] - 2026-08-11

### Fixed

- Fixed a possible dedicated-server crash while resolving item names.
- Bare trait and variant keys in plugins now share the `modularshoot:` namespace with guns, so matching entries merge correctly.
- Zero-speed bullets no longer linger forever; partially unmatched plugin tags no longer raise a false error, and valid Java API gun bindings are no longer reported missing.
- Corrected first-person recoil so the muzzle lifts slightly on firing.

### Improved

- Invalid damage types, corrupted state data, slot numeric overflow, and shared mutable references no longer cause crashes.
- Uninstall respects listener modifications, tooltip counts and over-capacity checks agree, logout clears throttle tables, and reload validation includes binding and shooter summaries.
- 3D bullet lighting uses interpolated positions; English/Chinese localization, shipped-data decoding, and sync round-trip coverage were strengthened.

## [0.1.4] - 2026-08-10

### Added

- Dynamic gun definition providers can generate guns per player or at runtime, and every framework query benefits.
- Plugins can add chosen slot types and amounts, even new types; installation matching and tooltips use effective capacities.
- Non-forced uninstall checks for over-capacity and refuses with a reason when removal would leave a slot over capacity. Forced uninstall bypasses the check, and random uninstall skips unsafe candidates.

## [0.1.3] - 2026-08-08

### Added

- Gun definitions can declare namespaced numeric values; queries return the gun's base value plus the accumulated installed-plugin values.

### Fixed

- Fixed visual bounce of high-speed bullets by sharing one time base per frame.
- Fixed transparent areas of square bullet textures occluding bullets behind them.

## [0.1.2] - 2026-08-08

### Changed

- Removed default hit particles; hit visuals are left to event listeners. Data-driven hit sounds remain, and cancelling the event still skips the default sound.

### Improved

- Redrew the default bullet texture for a clearer look.

## [0.1.1] - 2026-08-08

### Added

- Added first-person firing recoil: the gun kicks back, the muzzle rises, and both settle quickly in sync with the third-person arm and per-shot texture.
- Shoot-predicate failure messages and state displays support `lang:` localization keys.

### Improved

- Tooltips and command feedback now use translation keys throughout, and example pack names, briefs, and descriptions live in language files.
- Datapack loading and validation logs are consistently in English.

