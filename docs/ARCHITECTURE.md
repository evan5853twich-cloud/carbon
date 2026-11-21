# Carbon architecture

## Boot flow

1. `dev.carbon.launcher.CarbonLauncher.main` parses flags and picks a `VersionProfile` from `VersionRegistry` (discovered with `ServiceLoader` across the `versions/*` modules).
2. If a `--game-jar` is given, a `GameClassLoader` is created **before** the module manager. It owns the mapped Minecraft jar and the `TransformerChain`.
3. `ModuleManager` is constructed with that game loader as its parent, so every module classloader can see Minecraft classes.
4. `FabricModAdapter` and `NeoForgeModAdapter` are registered alongside the built-in Carbon adapter.
5. `HotwireEngine` is constructed and published as a runtime service; the built-in `carbon-hotwire` module retrieves it.
6. Every jar in the mods directory is described through the adapters, duplicate ids are rejected, and the dependency graph is validated/topologically sorted.
7. Modules are enabled in dependency order, then `INIT`, `POST_INIT`, side-specific init and `READY` are posted.
8. If not in dry-run mode, Minecraft's `main` is invoked reflectively through the `GameClassLoader`.

## Classloader topology

```
Bootstrap / platform / app classloader
        ^
        |  (parent)
GameClassLoader  -- loads mapped Minecraft jar, applies ASM transformers
        ^
        |  (parent)
ModuleClassLoader (one per module) -- child-first for module classes,
                                      parent-only for java.*, dev.carbon.api.*,
                                      dev.carbon.core.*, net.minecraft.*, logging
```

Why one loader per module:
- Isolation stops two mods shipping conflicting copies of a library from clobbering each other.
- `URLClassLoader.close()` releases jar file handles.
- Dropping the last strong reference lets the JVM unload that module's classes — the basis of Hotwire.

## Injection point

`GameClassLoader.findClass` intercepts only classes listed by a transformer's `targets()`. Everything else delegates to the parent URLClassLoader. Transformers receive raw bytecode plus a `TransformContext` (class name, loader, game version) and return rewritten bytecode.

This is intentionally small: real hooks (screen injection, registry writes, tick callbacks) still need to be authored. They will live in `versions/vX/src/main/java/...` because class names and descriptors differ per Minecraft version.

## Lifecycle

`PRE_INIT -> INIT -> POST_INIT -> CLIENT_INIT | SERVER_INIT -> READY -> SHUTDOWN`

`ModuleManager.enable` replays every phase up to the current one, so a module added at runtime by Hotwire sees the same history as one loaded at boot. `CarbonModule.onLifecycle` dispatches to per-phase methods and posts a `LifecycleEvent`.

## Events

`SimpleEventBus` is synchronous and owner-aware. `unregisterAll(owner)` is called with the module instance during disable, which is what makes a live switch clean rather than leaving listeners firing from a dead module.

## Dependency resolution

`DependencyResolver`:
- validates mandatory dependencies and version ranges,
- detects cycles with a three-colour DFS,
- returns a topological order,
- exposes a reverse index used by Hotwire's disable cascade.

`minecraft`, `carbon`, `fabricloader`, `neoforge`, `forge` and `java` are treated as built-in capabilities.

## Version profiles

Each `versions/vX` module publishes a `VersionContribution` via `META-INF/services`. A profile carries the Mojang manifest id, required Java version, client/server main classes, mappings coordinate and a list of version-specific transformers. Adding a new Minecraft version is a new subproject, not a branch of the core.
