# Carbon

Carbon is a **from-scratch Minecraft Java Edition mod loader** written in Java 21. It is not a fork of Fabric, NeoForge or Forge. It has its own module format, its own classloader architecture, its own lifecycle, and a built-in live module manager called **Fiber**.

> **Status: foundation, not a playable game yet.** The loader core, module system, dependency resolver, Fabric/NeoForge metadata adapters, Fiber engine and version registry all build and are unit-tested. Bytecode hooks into Minecraft itself are still a stub, so Carbon cannot yet launch a real Minecraft client. See [ROADMAP.md](docs/ROADMAP.md) and [COMPATIBILITY.md](docs/COMPATIBILITY.md).

## Goals

- One loader that accepts **Carbon-native modules**, **Fabric mods** and **NeoForge mods** through a single unified pipeline.
- **Fiber** built in: switch modules on/off, reload, add, update and remove without restarting the game.
- Multi-version support: **1.21.1 primary**, plus **1.20.1** and **1.21.11**.
- No reliance on Forge/Fabric/NeoForge loader code — only metadata compatibility and API shims we write ourselves.

## Quick start

A private JDK 21 and Gradle 8.14.3 are already installed under `.tools/` (no system changes).

```bash
cd ~/carbon
export JAVA_HOME="$PWD/.tools/jdk-21.0.13.1+2"

./gradlew build                 # compile + run all tests
./gradlew :carbon-launcher:run --args='--dry-run --version 1.21.1'
./gradlew :carbon-launcher:run --args='--list-versions'
./tools/fetch-minecraft.sh 1.21.1 ./game
```

On Windows, `carbon.bat` does the same thing and points `JAVA_HOME` at the
bundled JDK, since this machine's default `JAVA_HOME` is a Java 8 runtime:

```bat
carbon.bat --list-versions
carbon.bat --dry-run --version 1.21.1
```

Boot flags:

| Flag | Meaning |
| --- | --- |
| `--version <id>` | `1.21.1`, `1.20.1`, `1.21.11` |
| `--side client\|server` | Defaults to `client` |
| `--mods <dir>` | Mods directory, defaults to `mods/` |
| `--game-jar <jar>` | Remapped Minecraft jar to launch |
| `--library <jar>` | Extra library on the game classpath (repeatable) |
| `--dry-run` | Boot loader and modules, skip game handoff |
| `--list-versions` | Print compiled version profiles |
| `-- <args>` | Arguments forwarded to Minecraft's `main` |

## Repository layout

```
carbon-api/              Pure Java API: metadata, lifecycle, events, runtime
carbon-core/             Module manager, isolated classloaders, dependency resolver, transformer chain
carbon-fiber/          Native live-mod-manager module + Modrinth client
carbon-compat-fabric/    fabric.mod.json -> Carbon descriptor, ModInitializer bridge
carbon-compat-neoforge/  neoforge.mods.toml -> Carbon descriptor, @Mod scanner
carbon-example-module/   Minimal native module used for demos
carbon-launcher/         Boot sequence, version selection, game handoff
versions/common/         Version profile + service provider interface
versions/v1_20_1/        1.20.1 profile (Java 17)
versions/v1_21_1/        1.21.1 profile (Java 21, default)
versions/v1_21_11/       1.21.11 profile (Java 21)
docs/                    Architecture, module format, Fiber, compatibility, roadmap
tools/                   Minecraft asset helpers
```

## Honest compatibility snapshot

| Capability | State |
| --- | --- |
| Carbon-native modules load, resolve, enable, disable, reload | Working + tested |
| Fiber toggle/cascade/queue/Modrinth client | Engine working + tested; in-game **Modules** and **Mod store** tabs implemented |
| Fabric `fabric.mod.json` parsing + `ModInitializer` entrypoint | Working scaffold |
| NeoForge `neoforge.mods.toml` parsing + `@Mod` class discovery | Working scaffold |
| Fabric API event emulation | Not implemented |
| NeoForge event bus / registry / capability emulation | Not implemented |
| Real Minecraft bytecode hooks (ASM) | Implemented: title/keybind screens and modded-server configuration handshake |
| Actually launching a Minecraft client | Working with Microsoft auth and quick-play multiplayer |
| Modded-server join handshake (NeoForge / Fabric API) | Implemented; handshake emulation only, not mod API parity |

Full native parity with Fabric API and NeoForge means reimplementing two large, moving APIs. That is the long pole of this project, not the loader skeleton.

## Docs

- [ARCHITECTURE.md](docs/ARCHITECTURE.md) — boot flow, classloader topology, injection points
- [MODULE_FORMAT.md](docs/MODULE_FORMAT.md) — `carbon-module.json` reference
- [FIBER.md](docs/FIBER.md) — how live switching works and its limits
- [COMPATIBILITY.md](docs/COMPATIBILITY.md) — exactly what "Fabric/NeoForge support" means today
- [ROADMAP.md](docs/ROADMAP.md) — milestones from here to a playable game
