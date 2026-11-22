# Fiber (built-in)

Fiber is not a wiring/redstone mod. It is a **live module manager** built into Carbon, inspired by the same idea as [irene's Hotwire](https://modrinth.com/mod/irenehotwire): add, remove, update and toggle mods while the game keeps running.

## What is implemented

- `FiberEngine.snapshot()` — unified view of every module: ecosystem, state, on/off, switch safety.
- `toggle(id)` — enable or disable one module.
- `disable(id)` — disables every enabled module that depends on the target first, then the target.
- Safety gate — refuses a live switch when a module declares `hotSwappable: false`, returns `false` from `canDisableLive()`, or needs a world reload. The operation is queued in `TaskQueue` instead.
- Rollback — if a switch throws, modules already switched off are re-enabled in dependency order.
- `reload(id)` — disable + enable.
- `addJar(path)` — validates descriptor, game-version compatibility, duplicate id and mandatory dependencies before committing.
- `downloadAndAdd(project, version)` and `search(query)` — Modrinth API v2 client using `java.net.http`.
- `FiberFrontend` — UI hook; `ConsoleFrontend` is implemented and used in tests/dry runs.
- **In-game UI** (`carbon-ingame`): a **Fiber** button on the title screen and **H** on any screen open a two-tab manager:
  - **Modules** — live toggle/pagination for every loaded module (Fabric and NeoForge shown with their ecosystem).
  - **Mod store** — search Modrinth, install, update and uninstall jars while the game runs.
  Manual mod installs stay in the mod store. Server probing/reconciliation is CLI-only via `--sync-server`; it is not a menu in game.
  All network work runs off the render thread. The hooks are ASM transformers so they work with the mapped game jar without a compile-time dependency on Minecraft.
- `FiberStore` — persistent install index (`fiber-installed.json`), Modrinth search/version resolution, loader preference, SHA-1 + size verification, atomic downloads, and rollback when injection fails.
- `ModuleManager.remove(id)` — full unload for store uninstalls (shutdown, listener cleanup, classloader close, registry removal).
- `ServerModProbe` — 1.7+ Server List Ping. Reads `version.name` and any `modinfo`/`mods`/`forgeData.mods` list a server publishes.
- **Modded-server join handshake** (`carbon-ingame`): a minimal ASM patch lets a vanilla-based Carbon client pass configuration negotiation on NeoForge 21.1.x and Fabric API 1.21.1 servers. NeoForge answers `neoforge:register`, `neoforge:network`, the registry/enum/feature-flag tasks, and Backpacked's `/ack` task. Fabric answers `minecraft:register`, `c:version`, `c:register`, and the optional registry-sync completion. PLAY is only claimed when a live log confirms it.

## Joining a NeoForge server

No per-server config is required. Fiber advertises a built-in NeoForge channel set plus a bundled generated compatibility catalog, so first join works without a manual channel file. A "missing channel" failure contains no version or flow, so Fiber does not write empty placeholders; those would make every later negotiation fail again. After a successful negotiation, the authoritative per-protocol channel versions from `neoforge:network` are saved in the shared `fiber-neoforge-channels.json` cache and reused. Version/flow mismatch failures are also learned from the server's own `neoforge:modded_network_setup_failed` payload. Extra optional entries are ignored by servers that do not use them.

When launched with `--quickPlayMultiplayer`, Fiber also retries an early disconnect every 15 seconds until negotiation succeeds, so a temporarily offline target server does not require relaunching the game. Retrying stops once PLAY is reached.

`protocol` is `CONFIGURATION`, `PLAY`, or `BOTH`; `flow` is `CLIENTBOUND`, `SERVERBOUND`, or `NONE`. The cache is generated automatically. If negotiation cannot be resolved, Fiber also writes the server's last reported requirements to `fiber-neoforge-missing-channels.txt` for debugging.

This is handshake emulation only. It does **not** provide NeoForge/FML mod APIs, registry sync, configs, or runtime compatibility; most real mod content will still not work after joining. Mod-specific configuration tasks beyond the built-in acknowledgements may still prevent PLAY on some servers.

## Joining a Fabric server

Fabric API 1.21.1 advertises configuration channels with `minecraft:register` followed by a sentinel ping. Fiber detects that handshake from the advertised channel list, suppresses the vanilla pong, and replies with only the channels it can answer: `minecraft:register`, `c:version`, and `c:register`. Common version negotiation replies with version `1`; common register replies with the server's phase and an empty client receiver set. Fabric registry sync is deliberately not advertised, so Fabric's own `canSend()` check skips that task instead of sending registry data a vanilla client cannot apply. If a mod ignores that check and sends `fabric:registry/sync/direct`, Fiber consumes chunks and acknowledges the empty end marker.

This is the same plug-and-play path as NeoForge: no per-server channel file and no in-game server-sync menu. No Fabric channels are written into the NeoForge cache. As with NeoForge, this is handshake emulation only — no Fabric API event/mod API parity, registry remapping, or mod content compatibility is claimed.

## Live verification status (2026-11-22)

- **Verified:** saved Microsoft multiplayer auth (`evan5853_yt`) works on a
  vanilla-compatible server through the standalone ViaProxy bridge. The launcher
  detected CubeCraft's custom version string, provisioned the Carbon session
  into ViaProxy, translated `1.21.1 -> 1.21.11`, and the bridge logged
  `Configuration finished! Switching to PLAY state`. The client logged
  `Configuration stage: FINISH` and remained connected.
- **Under investigation:** NeoForge `85.155.121.29:19981` (`21.1.264`, MC
  `1.21.1`) completes its packet ACKs but does not send configuration `FINISH`;
  no PLAY is claimed for that target.
- **Pending:** live PLAY verification on a public Fabric server. Handshake body
  tests pass, but no public candidate has yet produced a confirmed PLAY log.

These are handshake/compatibility checks only; they do not imply Fabric API or
NeoForge FML parity.

## Not implemented yet
- Real class-unload verification (currently best-effort via classloader close + GC eligibility).
- World-save/reopen flow for modules with `requiresWorldReload`.
- A globally authoritative server mod list: the vanilla status packet has no mod field. When a server does not publish one, Fiber only proposes installs it can identify; it never removes local mods based on a guess.
- Fabric API / NeoForge FML event emulation — see `COMPATIBILITY.md`. Most real mods will still fail at runtime when they call those APIs.
- Update-all sweep and zip-based bug reports.
- Roadmap only: an optional IP popularity scan that looks up a server address publicly and proposes a curated mod list for that server. This is not implemented.

## Why live switching works at all

Every module lives in its own `ModuleClassLoader`. Disabling means: call `onShutdown`, unregister its event listeners, close its classloader, drop the manager's reference. Enabling means: build a fresh loader from the same jar, reconstruct the entrypoint, replay all lifecycle phases. Because the classloader is disposable, its classes can be collected — that is the JVM feature the original Fiber also exploits.

## Console use

Fiber is published as a runtime service by the launcher, so custom frontends (or a server console command) can grab it:

```java
FiberEngine engine = context.service(FiberEngine.class).orElseThrow();
engine.snapshot().forEach(row -> System.out.println(row.id() + " " + row.state()));
engine.toggle("carbon-example");
engine.tasks().all().forEach(System.out::println);
```
