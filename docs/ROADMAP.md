# Carbon roadmap

## M0 — Foundation (done)

- [x] Java 21 / Gradle 8 multi-project build, private toolchain
- [x] Unified `ModuleMetadata` and version-range parser
- [x] Owner-aware event bus and lifecycle
- [x] Dependency resolver with cycles, ranges and reverse index
- [x] One classloader per module, closeable for hot-swap
- [x] Fabric and NeoForge descriptor adapters + entrypoint wrappers
- [x] Hotwire engine: toggle, cascade, queue, rollback, Modrinth client
- [x] Version profiles for 1.20.1 / 1.21.1 / 1.21.11
- [x] Launcher with dry-run mode and 19 passing tests

## M1 — Make the game boot

- [ ] Fetch and remap a named Minecraft jar (`tools/fetch-minecraft.sh` gets the obfuscated jars)
- [ ] Split merged client/server jar with Mojang official mappings
- [ ] First real ASM transformer in `versions/v1_21_1`
- [ ] Boot `net.minecraft.client.main.Main` through `GameClassLoader`
- [ ] Smoke test: vanilla client reaches the title screen with Carbon modules loaded

## M2 — Carbon registry + events

- [ ] Hook registry freeze/unfreeze points
- [ ] `RegistryEvent`-style Carbon events
- [ ] Block/item registration API for native modules
- [ ] Tick and client-lifecycle events
- [ ] Hotwire in-game screen behind `HotwireFrontend`

## M3 — Ecosystem shims

- [ ] Fabric API subset: registries, lifecycle events, networking basics
- [ ] NeoForge subset: FML event bus, `RegisterEvent`, mod lifecycle
- [ ] Compatibility test jars built from real small mods
- [ ] Hotwire live-switch tests against those shims

## M4 — Multi-version

- [ ] Port M1–M2 hooks to 1.20.1 (Java 17) and 1.21.11
- [ ] Version-gated transformers selected from `VersionProfile`
- [ ] Single module jar targeting all three profiles

## M5 — Hardening

- [ ] Class-unload verification and leak detection
- [ ] World-save/reopen flow for `requiresWorldReload` modules
- [ ] Signed update manifests, checksum-verified Modrinth downloads
- [ ] Crash attribution and bug-report bundles

## Scope reality check

M0 is a solid few-thousand-line foundation. M1 is weeks of careful bytecode work. M3 is the multi-month/multi-year part: Fabric API and NeoForge are large, versioned targets. Nothing in this repository pretends otherwise.
