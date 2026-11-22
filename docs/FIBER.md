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
- `FiberStore` — persistent install index (`fiber-installed.json`), Modrinth search/version resolution, loader preference, SHA-1 + size verification, atomic downloads, required dependency auto-install, and rollback when injection fails.
- **Loader API provisioning** (`FiberApiSetup`, `ApiJarProvider`, `DirectoryApiProvider`): on first launch Carbon downloads Fabric API + Fabric Loader (and unpacks the 50 jar-in-jar API modules) into `carbon-apis/fabric`, and the NeoForge universal/FML/event-bus/config jars into `carbon-apis/neoforge`. `ModuleManager` adds only the matching loader's jars to each module's private `ModuleClassLoader`, so Fabric and NeoForge APIs coexist in one live session. Override the directory with `--api-dir`. Dependencies already satisfied this way (`fabric`, `fabric-api`, `neoforge`, `fml`, `eventbus`) are treated as built-ins.
- `ModuleManager.remove(id)` — full unload for store uninstalls (shutdown, listener cleanup, classloader close, registry removal).
- `ServerModProbe` — 1.7+ Server List Ping. Reads `version.name` and any `modinfo`/`mods`/`forgeData.mods` list a server publishes.
- **Modded-server join handshake** (`carbon-ingame`): a minimal ASM patch lets a vanilla-based Carbon client pass configuration negotiation on NeoForge 21.1.x and the tested Fabric API 1.21.1 handshake. NeoForge answers `neoforge:register`, `neoforge:network`, the registry/enum/feature-flag tasks, Framework channels, and the Bad Packets channel-sync registration. Fabric answers `minecraft:register`, `c:version`, `c:register`, and the optional registry-sync completion. PLAY is only claimed when a live log confirms it.

## Joining a NeoForge server

No per-server config is required. Fiber advertises a built-in NeoForge channel set plus the bundled 1017-channel shared catalog, so first join works without a manual channel file. Query components are deduplicated by channel id and protocol, preferring entries with explicit version/flow; `c:version` and `c:register` are not advertised through NeoForge's registry. Authoritative per-protocol versions from `neoforge:network` are saved in the shared `fiber-neoforge-channels.json` cache and reused.

A "missing channel" failure contains no version or flow. Fiber teaches itself by advertising an empty optional component for that id in both CONFIGURATION and PLAY. Servers that need nothing more accept it immediately; servers that need an exact version or flow report it on the next connection, and Fiber learns that value from the server's own `neoforge:modded_network_setup_failed` payload. Learning-triggered reconnects are delayed 5 seconds so they do not race the disconnect handler. Extra optional entries are ignored by servers that do not use them.

On modded connections, Fiber also discards server recipe and command trees it cannot decode and ignores registry entries/tag groups for registries the vanilla client does not have. Vanilla connections keep the strict decoders and strict registry/tag behavior. The client-side `minecraft:register` reply is limited to channels the server actually registered plus Fiber's handshake channels; sending the whole learned catalog would exceed NeoForge's 2048 ad-hoc channel limit.

When launched with `--quickPlayMultiplayer`, Fiber retries an early disconnect every 15 seconds, so a temporarily offline target server does not require relaunching the game. Retries stop once PLAY is reached.

`protocol` is `CONFIGURATION`, `PLAY`, or `BOTH`; `flow` is `CLIENTBOUND`, `SERVERBOUND`, or `NONE`. The cache is generated automatically. If negotiation cannot be resolved, Fiber also writes the server's last reported requirements to `fiber-neoforge-missing-channels.txt` for debugging.

This is **minimal handshake emulation only**, not NeoForge FML parity. It does **not** provide mod APIs, real registry sync, mod configs, or runtime compatibility; most real mod content will still not work after joining. Recipe/command/registry/tag skipping exists only to get past vanilla client decoding. Mod-specific configuration tasks beyond the built-in acknowledgements may still prevent PLAY on some servers.

## Joining a Fabric server

Fabric API 1.21.1 advertises configuration channels with `minecraft:register` followed by a sentinel ping. Fiber detects that handshake from the advertised channel list, suppresses the vanilla pong, and replies with only the channels it can answer: `minecraft:register`, `c:version`, and `c:register`. Common version negotiation replies with version `1`; common register replies with the server's phase and an empty client receiver set. Fabric registry sync is deliberately not advertised, so Fabric's own `canSend()` check skips that task instead of sending registry data a vanilla client cannot apply. If a mod ignores that check and sends `fabric:registry/sync/direct`, Fiber consumes chunks and acknowledges the empty end marker.

This is the same plug-and-play path as NeoForge: no per-server channel file and no in-game server-sync menu. No Fabric channels are written into the NeoForge cache. As with NeoForge, this is handshake emulation only — no Fabric API event/mod API parity, registry remapping, or mod content compatibility is claimed.

## Live verification status (2026-11-22)

- **Verified locally:** a NeoForge 21.1.264 server with Framework, Backpacked
  and Bad Packets reaches PLAY and stays connected. The final client log shows
  `Configuration stage: FINISH`, `Discarding 1301 server recipes unsupported by
  this client`, and `Discarding server command tree unsupported by this client`;
  the server log shows `evan5853_yt joined the game`. A clean-cache rerun with
  `fiber-neoforge-channels.json` removed also reached PLAY with only the bundled
  catalog (`Loaded 1008 channels`), confirming first-join plug-and-play behavior.
- **Verified:** saved Microsoft multiplayer auth (`evan5853_yt`) works on a
  vanilla-compatible server through the standalone ViaProxy bridge. The launcher
  detected CubeCraft's custom version string, provisioned the Carbon session
  into ViaProxy with `ACCOUNT` auth, translated `1.21.1 -> 1.21.11`, and the
  bridge logged `Configuration finished! Switching to PLAY state`. The client
  logged `Configuration stage: FINISH` and remained connected.
- **Reaches PLAY login, then server-side disconnect:** NeoForge
  `85.155.121.29:19981` (21.1.264, MC 1.21.1) and `185.83.155.27:25583`
  (21.1.266) both complete configuration after learning the server's observed
  channels, ignoring unsupported registry/tag entries, and sending a bounded
  `minecraft:register` reply. Both then disconnect with `Invalid player data`.
  Minecraft bytecode confirms this comes from the server failing to place the
  player in the world, so it is server-side/mod-data related and is not
  fixable from the Fiber client handshake.
- **Pending:** live PLAY verification on a confirmed public Fabric server.
  `185.83.155.27:25583` was previously mislabeled Fabric but is NeoForge
  21.1.266. Handshake body tests pass; no public Fabric target has yet produced
  a confirmed PLAY log.

These are handshake/compatibility checks only; they do not imply Fabric API or
NeoForge FML parity. Cross-version routing remains standalone ViaProxy, not
native Carbon packet translation.

## Not implemented yet
- Real class-unload verification (currently best-effort via classloader close + GC eligibility).
- World-save/reopen flow for modules with `requiresWorldReload`.
- A globally authoritative server mod list: the vanilla status packet has no mod field. When a server does not publish one, Fiber only proposes installs it can identify; it never removes local mods based on a guess.
- Full Fabric Loader / NeoForge FML **runtime** parity — see `COMPATIBILITY.md`. The real API jars are now present and a plain NeoForge mod (`appleskin`, which needs FML configs and event-bus registration) loads and enables in the isolated harness. This is **class-loading compatibility**, not mod-content compatibility: FML events are never posted, mixins are not applied, and the Fabric event bus is not driven.
- **Fabric bytecode remapping.** Production Fabric mods reference Minecraft's intermediary names (`net.minecraft.class_8710`); Carbon runs the Mojang-named game jar and has no intermediary→named remapper, so Fabric mods that touch Minecraft classes still fail to link. Adding the Fabric API jars does not solve this. Implementing a tiny-remapper inside the module classloader is a separate piece of work, and even that would not apply mixins.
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
