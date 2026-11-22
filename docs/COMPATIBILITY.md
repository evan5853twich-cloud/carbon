# Fabric and NeoForge compatibility — what it actually means

You asked for **native** support for both mod ecosystems. Here is the precise, non-marketing answer about where that stands.

## The unified pipeline (done)

Both ecosystems are first-class inputs to `ModuleManager`, not bolted-on loaders:

| Stage | Carbon | Fabric | NeoForge |
| --- | --- | --- | --- |
| Detect jar | `carbon-module.json` | `fabric.mod.json` | `META-INF/neoforge.mods.toml` or legacy `META-INF/mods.toml` |
| Parse descriptor | `MetadataReader` | `FabricModParser` | `NeoForgeModParser` (TOML) |
| Normalized model | `ModuleMetadata` | `ModuleMetadata` | `ModuleMetadata` |
| Entrypoint discovery | `entrypoints.main` | `entrypoints.main` / `client` / `server` | ASM scan for `@Mod("id")` |
| Runtime wrapper | `CarbonModule` | `FabricModuleWrapper` | `NeoForgeModuleWrapper` |
| Dependency graph, lifecycle, Fiber | shared | shared | shared |

That part is real, compiled and unit-tested at the core level.

## What is still missing for full parity

A mod jar is metadata **plus calls into its loader's API**. Loading the class is easy; making `net.fabricmc.fabric.api.*` or `net.neoforged.fml.*` calls actually do something is the hard part.

| API surface | State |
| --- | --- |
| Fabric `ModInitializer.onInitialize` / client / server | Bridged |
| Fabric API mod-facing (registry callbacks, networking, events, transfer, rendering) | Not implemented |
| NeoForge `@Mod` constructor | Bridged |
| NeoForge FML event bus, `@EventBusSubscriber`, registries, capabilities, networking, config | Not implemented |
| Sinytra-style Fabric-on-NeoForge API translation | Not implemented |

So: a plain Fabric entrypoint class will be constructed, and a plain `@Mod` class will be constructed. A mod that calls Fabric API or NeoForge FML will hit `NoClassDefFoundError` until those shims exist. **Carbon is not yet a drop-in replacement for either loader.**

The server-join handshake described in `FIBER.md` is separate from this table. It answers the wire-level configuration packets needed to enter a modded server; it does not implement the mod-facing Fabric API or NeoForge FML APIs listed above.

## Why this is the honest plan

"Native support" here means Carbon implements compatibility itself — we are not embedding Fabric Loader or NeoForge, and we are not shipping Forge/Fabric jars. The path to real parity is:

1. Write version-specific bytecode hooks so vanilla registration points are observable.
2. Implement a Carbon event/registry layer on those hooks.
3. Map Fabric API calls onto that layer (the smaller surface first: `Registry`, `ClientLifecycleEvents`, `UseBlockCallback`).
4. Map NeoForge FML calls onto that layer (event bus + `RegisterEvent` first).
5. Expand until the compatibility matrix is green for the mods you care about.

The modular design means this work is additive: the loader, Fiber and version profiles do not change when an API shim lands.

## Practical alternative while Carbon matures

If you need a playable instance today, NeoForge + Sinytra Connector + Forgified Fabric API already runs both ecosystems on 1.21.1. Carbon is the from-scratch project you asked for; that combination is the reference behaviour to match, not a dependency of this codebase.
