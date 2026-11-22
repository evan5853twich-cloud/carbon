# Windows deployment (main PC)

Carbon is installed on the Windows PC at:

```
C:\Users\User\carbon\
  jdk\                     portable Temurin JDK 21.0.13.1+2 (x64)
  dist\lib\*.jar           Carbon launcher + modules + dependencies
  tools\                   prepare_game.py, mojang_to_tiny.py, tiny-remapper-fat.jar
  game\                    prepared Minecraft 1.21.1 jar, libraries, classpath, mods, run
  play.bat / play.ps1      launch Minecraft through Carbon
  prepare.bat / prepare.ps1 regenerate the game jar/libraries (after version changes)
  install.bat / install.ps1 unpack the portable JDK
  screenshot.ps1, *.ps1     deployment diagnostics
```

## Play

Double-click the desktop shortcut **Carbon Minecraft 1.21.1**
(or run `C:\Users\User\carbon\play.bat`) for offline singleplayer.

For real multiplayer, skins and your own account, double-click
**Carbon Minecraft 1.21.1 (Online)** (or run `play-online.bat`). On first use
it prints an Azure device code — open the displayed URL and enter the code.
The session token is cached in `C:\Users\User\carbon\session.json`.

In game, press **H** on any screen or click the **Hotwire** button on the title
screen to open the built-in manager: live modules, a Modrinth store (install /
update / uninstall) and a server mod-list checker.

For a server running a different Minecraft version, use the desktop shortcut
**Carbon Minecraft (Any Server Version)** (`play-anyversion.bat`). It asks for a
server address, starts a local ViaProxy translator from `bridge\ViaProxy.jar`,
and auto-connects the game. Online-mode servers additionally require a Microsoft
account to be added once with `setup-bridge-account.bat`; see `CROSS_VERSION.md`.

This launches singleplayer with:

- username `CarbonPlayer` (offline; no Microsoft account)
- 4 GB heap
- 854x480 window
- Prism Launcher's existing assets (`%APPDATA%\PrismLauncher\assets`, index `17`)

## Re-preparing the game

If you change Carbon or target a different Minecraft version:

```
cd C:\Users\User\carbon
prepare.bat
```

`prepare.ps1` calls `tools/prepare_game.py --version 1.21.1 --os windows`,
which downloads the official client/server jars, Mojang mappings, and
Windows libraries, then remaps a named jar into `game\1.21.1-named.jar`.

## Notes

- Remote launches over SSH/Task Scheduler run in a non-interactive window
  station, so the game may start without a visible window. Always launch via
  the desktop shortcut from your own logged-in session.
- The main PC previously had only Java 8; Carbon ships its own JDK 21, so no
  system Java changes were made.
- Fabric API / NeoForge FML API emulation is not implemented yet. Carbon can
  parse Fabric and NeoForge metadata and invoke their entrypoints, but most
  real-world mods that depend on those APIs will not work yet.
- To add a mod, drop it in `C:\Users\User\carbon\game\mods`.
