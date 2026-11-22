# Hotwire (built-in)

Hotwire is not a wiring/redstone mod. It is a **live module manager** built into Carbon, inspired by the same idea as [irene's Hotwire](https://modrinth.com/mod/irenehotwire): add, remove, update and toggle mods while the game keeps running.

## What is implemented

- `HotwireEngine.snapshot()` — unified view of every module: ecosystem, state, on/off, switch safety.
- `toggle(id)` — enable or disable one module.
- `disable(id)` — disables every enabled module that depends on the target first, then the target.
- Safety gate — refuses a live switch when a module declares `hotSwappable: false`, returns `false` from `canDisableLive()`, or needs a world reload. The operation is queued in `TaskQueue` instead.
- Rollback — if a switch throws, modules already switched off are re-enabled in dependency order.
- `reload(id)` — disable + enable.
- `addJar(path)` — validates descriptor, game-version compatibility, duplicate id and mandatory dependencies before committing.
- `downloadAndAdd(project, version)` and `search(query)` — Modrinth API v2 client using `java.net.http`.
- `HotwireFrontend` — UI hook; `ConsoleFrontend` is implemented and used in tests/dry runs.
- **In-game UI** (`carbon-ingame`): a **Hotwire** button on the title screen and **H** on any screen open a three-tab manager:
  - **Modules** — live toggle/pagination for every loaded module (Fabric and NeoForge shown with their ecosystem).
  - **Mod store** — search Modrinth, install, update and uninstall jars while the game runs.
  - **Server sync** — status-ping a server, show its version/advertised mods, and apply an add/remove plan.
  All network work runs off the render thread. The hooks are ASM transformers so they work with the mapped game jar without a compile-time dependency on Minecraft.
- `HotwireStore` — persistent install index (`hotwire-installed.json`), Modrinth search/version resolution, loader preference, SHA-1 + size verification, atomic downloads, and rollback when injection fails.
- `ModuleManager.remove(id)` — full unload for store uninstalls (shutdown, listener cleanup, classloader close, registry removal).
- `ServerModProbe` — 1.7+ Server List Ping. Reads `version.name` and any `modinfo`/`mods`/`forgeData.mods` list a server publishes.

## Not implemented yet
- Real class-unload verification (currently best-effort via classloader close + GC eligibility).
- World-save/reopen flow for modules with `requiresWorldReload`.
- A globally authoritative server mod list: the vanilla status packet has no mod field. When a server does not publish one, Hotwire only proposes installs it can identify; it never removes local mods based on a guess.
- Fabric API / NeoForge FML event emulation — see `COMPATIBILITY.md`. Most real mods will still fail at runtime when they call those APIs.
- Update-all sweep and zip-based bug reports.

## Why live switching works at all

Every module lives in its own `ModuleClassLoader`. Disabling means: call `onShutdown`, unregister its event listeners, close its classloader, drop the manager's reference. Enabling means: build a fresh loader from the same jar, reconstruct the entrypoint, replay all lifecycle phases. Because the classloader is disposable, its classes can be collected — that is the JVM feature the original Hotwire also exploits.

## Console use

Hotwire is published as a runtime service by the launcher, so custom frontends (or a server console command) can grab it:

```java
HotwireEngine engine = context.service(HotwireEngine.class).orElseThrow();
engine.snapshot().forEach(row -> System.out.println(row.id() + " " + row.state()));
engine.toggle("carbon-example");
engine.tasks().all().forEach(System.out::println);
```
