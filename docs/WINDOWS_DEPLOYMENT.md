# Windows launcher

Carbon ships as a portable Windows x64 ZIP with a classic desktop launcher.
No system Java, Python, scripts or manual game preparation are required.

## Build the release

On Linux with JDK 21, `curl`, `unzip` and `python3`:

```bash
./tools/build-windows-dist.sh
```

The script:

1. runs `installDist` to build the Carbon jars,
2. copies them plus the icon, launcher config and TinyRemapper into a staging
   folder,
3. downloads a Temurin JRE 21 Windows x64 runtime from Adoptium,
4. builds `Carbon.exe` with launch4j (downloaded from Maven Central on demand),
5. writes `README.txt` and `install.ps1`, then zips everything.

Outputs:

```
build/windows-dist/Carbon/                  extracted launcher
build/windows-dist/Carbon/Carbon.exe        Windows GUI executable
build/windows-dist/Carbon-windows-x64.zip   public distribution
```

Downloads are cached under `.tools/windows-dist-cache` and `.tools/launch4j`,
so later builds are offline apart from Gradle dependency checks.

## Build the MSI installer

WiX cannot emit an MSI on Linux, so this step runs on Windows. Generate the WiX
source from the staged Linux build first:

```bash
python3 tools/generate-msi-wxs.py build/windows-dist/Carbon build/windows-dist/Carbon.wxs
```

Copy `build/windows-dist/Carbon/` and `Carbon.wxs` to the Windows machine, then
run (with WiX 5 installed as a dotnet tool):

```powershell
powershell -ExecutionPolicy Bypass -File tools/build-windows-msi.ps1 `
  -StageDir  C:\path\to\Carbon `
  -Wxs       C:\path\to\Carbon.wxs `
  -Output    C:\path\to\Carbon-windows-x64.msi `
  -WixExe    C:\path\to\wix.exe `
  -DotnetRoot C:\path\to\dotnet
```

The generated WiX source installs 64-bit, per-machine into
`C:\Program Files\Carbon`, creates Desktop and Start Menu shortcuts, registers
the Add/Remove Programs entry, and embeds the whole staged tree in one MSI.
Component GUIDs are derived from relative file paths, so rebuilding does not
change component identities.

Silent install / uninstall:

```powershell
msiexec.exe /i Carbon-windows-x64.msi /qn /norestart
msiexec.exe /x Carbon-windows-x64.msi /qn /norestart
```

## Install on Windows

1. Extract `Carbon-windows-x64.zip` anywhere (for example
   `C:\Users\<you>\Carbon`). The folder is portable; do not move `Carbon.exe`
   away from `lib\`, `jre\` and `tools\`.
2. Double-click **Carbon.exe**. Optionally right-click `install.ps1` and choose
   *Run with PowerShell* to add a Desktop shortcut.
3. Choose a Minecraft version and press **PLAY**. On first play Carbon downloads
   the official Mojang client/server jars, libraries, assets and mappings, then
   remaps the game once. About 200 MB is cached in
   `%LOCALAPPDATA%\Carbon\game` (or the folder set in **Settings**).

The launcher downloads Minecraft files from Mojang, so the first play needs an
internet connection. Later launches are local. The JRE is bundled, so Windows
does not need a Java installation.

Because this build is not code-signed, Windows SmartScreen may warn on the
first run. Only run the executable if it came from the official Carbon release.

## Account and settings

Use **Sign in with Microsoft** in the launcher for skins and real multiplayer.
The device-code flow prints a URL and code; the resulting session is cached in
`%USERPROFILE%\.carbon\session.json` and reused automatically. The Play button
starts the game with that account; without a saved session the launcher starts
the sign-in flow itself.

**Settings** controls the install/cache directory, heap size (default 4 GB) and
game window size (default 1000x600).

## Mods

- The launcher's **Mods** tab can add, enable/disable, remove and refresh mod
  JARs in the installation's `mods` folder.
- In game, press **H** or click **Fiber** on the title screen for the live
  **Modules** and **Mod store** screens. Install, update, toggle and remove
  mods without restarting the client.
- Dependencies are installed automatically from Modrinth, and cross-version
  servers are routed through a local ViaProxy bridge started by Carbon.
- There is no in-game **Server sync** tab. Server-driven mod lists remain a
  command-line feature (`--sync-server`) for host operators.

## Compatibility notes

- Fabric live injection uses isolated module classloaders and replays loader
  entrypoints/lifecycle. Full Fabric API, mixin and intermediary-name parity is
  not available; unsupported mods are reported instead of silently failing.
- NeoForge mod joins use a minimal FML handshake emulation, not full FML parity.
- Advanced command-line entry points still work: invoke `Carbon.exe` with
  explicit options (for example `--version`, `--game-jar`, `--classpath-file`,
  `--mods`, `--login`, `--bridge-server`, `--sync-server`, then `--` and the
  Minecraft arguments). Passing any options keeps the headless boot path; see
  `docs/FIBER.md` and `docs/CROSS_VERSION.md`.

## Legacy main-PC layout

Earlier manual deployments used `C:\Users\User\carbon\` with `play.bat`,
`prepare.ps1` and a portable JDK. Those scripts are superseded by the MSI
install; the old folder is left untouched. Copy
`C:\Users\User\carbon\session.json` to `%USERPROFILE%\.carbon\session.json`
and any mods from `game\mods` into the new installation's `mods` folder.
The saved Microsoft account is then reused automatically.
