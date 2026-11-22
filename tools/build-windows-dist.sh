#!/usr/bin/env bash
# Build a public, portable Windows x64 Carbon distribution from Linux.
#
# Output:
#   build/windows-dist/Carbon/                 extracted launcher (Carbon.exe)
#   build/windows-dist/Carbon-windows-x64.zip  distributable ZIP
#
# The package is self-contained: Temurin JRE 21, Carbon jars, TinyRemapper and
# the launcher icon. Minecraft itself is downloaded from Mojang on first play.
set -euo pipefail

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$PROJECT_ROOT"

DIST_DIR="$PROJECT_ROOT/build/windows-dist"
STAGE="$DIST_DIR/Carbon"
ZIP_FILE="$DIST_DIR/Carbon-windows-x64.zip"
CACHE="$PROJECT_ROOT/.tools/windows-dist-cache"
LAUNCH4J="$PROJECT_ROOT/.tools/launch4j"
JRE_ZIP="$CACHE/jre21-windows-x64.zip"
JRE_URL='https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jre/hotspot/normal/eclipse?project=jdk'
L4J_VERSION='3.50'
MAVEN='https://repo1.maven.org/maven2'

JAVA_BIN=""
if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/java" ]]; then
  JAVA_BIN="$JAVA_HOME/bin/java"
elif [[ -x "$PROJECT_ROOT/.tools/jdk-21.0.13.1+2/bin/java" ]]; then
  JAVA_BIN="$PROJECT_ROOT/.tools/jdk-21.0.13.1+2/bin/java"
else
  JAVA_BIN="$(command -v java)"
fi
JAR_BIN="${JAVA_BIN%/java}/jar"
export JAVA_HOME="${JAVA_BIN%/bin/java}"

log() { printf '\n\033[1;32m==>\033[0m %s\n' "$*"; }
download() { curl -fsSL --retry 3 --max-time 600 -o "$2" "$1"; }

log 'Building Carbon distribution jars'
./gradlew installDist --no-daemon -q

log 'Preparing staging directory'
rm -rf "$STAGE" "$ZIP_FILE"
mkdir -p "$STAGE/lib" "$STAGE/tools" "$CACHE"
cp carbon-launcher/build/install/carbon-launcher/lib/*.jar "$STAGE/lib/"
LAUNCHER_JAR="$(find "$STAGE/lib" -maxdepth 1 -name 'carbon-launcher-*.jar' -print -quit)"
if [[ -z "$LAUNCHER_JAR" ]]; then
  echo 'error: carbon-launcher jar missing from installDist output' >&2
  exit 1
fi
mv "$LAUNCHER_JAR" "$STAGE/lib/carbon-launcher.jar"
cp packaging/carbon.ico "$STAGE/carbon.ico"
cp .tools/mc/tiny-remapper-fat.jar "$STAGE/tools/tiny-remapper-0.12.0-fat.jar"
cp packaging/launch4j.xml.in "$STAGE/launch4j.xml"

# A minimal valid jar is wrapped into Carbon.exe. Every real class comes from
# lib/*, so the running JVM sees exactly one copy of each class.
EMPTY_DIR="$(mktemp -d)"
trap 'rm -rf "$EMPTY_DIR"' EXIT
"$JAR_BIN" --create --file "$STAGE/boot.jar" -C "$EMPTY_DIR" .

log 'Fetching Temurin JRE 21 (Windows x64)'
if [[ ! -s "$JRE_ZIP" ]]; then
  download "$JRE_URL" "$JRE_ZIP"
fi
JRE_EXTRACT="$(mktemp -d)"
unzip -q "$JRE_ZIP" -d "$JRE_EXTRACT"
mkdir -p "$STAGE/jre"
cp -a "$JRE_EXTRACT"/*/. "$STAGE/jre/"
rm -rf "$JRE_EXTRACT"
if [[ ! -f "$STAGE/jre/bin/java.exe" ]]; then
  echo 'error: bundled JRE is missing bin/java.exe' >&2
  exit 1
fi

log 'Resolving launch4j'
mkdir -p "$LAUNCH4J/lib"
L4J_JARS=(
  'net/sf/launch4j/launch4j/3.50/launch4j-3.50.jar'
  'commons-beanutils/commons-beanutils/1.9.4/commons-beanutils-1.9.4.jar'
  'commons-logging/commons-logging/1.2/commons-logging-1.2.jar'
  'net/java/abeille/abeille/3.0/abeille-3.0.jar'
  'com/jgoodies/jgoodies-looks/2.5.2/jgoodies-looks-2.5.2.jar'
  'com/jgoodies/jgoodies-common/1.7.0/jgoodies-common-1.7.0.jar'
  'com/jgoodies/forms/1.2.1/forms-1.2.1.jar'
  'com/formdev/flatlaf/1.0/flatlaf-1.0.jar'
  'com/thoughtworks/xstream/xstream/1.4.15/xstream-1.4.15.jar'
  'org/apache/ant/ant/1.10.9/ant-1.10.9.jar'
  'xmlpull/xmlpull/1.1.3.1/xmlpull-1.1.3.1.jar'
  'xpp3/xpp3_min/1.1.4c/xpp3_min-1.1.4c.jar'
  'org/apache/ant/ant-launcher/1.10.9/ant-launcher-1.10.9.jar'
)
for coordinate in "${L4J_JARS[@]}"; do
  jar_name="${coordinate##*/}"
  target="$LAUNCH4J/lib/$jar_name"
  [[ -s "$target" ]] || download "$MAVEN/$coordinate" "$target"
done

WORKDIR_JAR="$LAUNCH4J/workdir-linux64-$L4J_VERSION.jar"
[[ -s "$WORKDIR_JAR" ]] || download "$MAVEN/net/sf/launch4j/launch4j/$L4J_VERSION/launch4j-$L4J_VERSION-workdir-linux64.jar" "$WORKDIR_JAR"
# launch4j resolves its head/*.o and w32api/*.a defaults next to its own jar.
WORKDIR_EXTRACT="$(mktemp -d)"
unzip -q "$WORKDIR_JAR" -d "$WORKDIR_EXTRACT"
cp -a "$WORKDIR_EXTRACT"/*/. "$LAUNCH4J/lib/"
chmod +x "$LAUNCH4J/lib/bin/ld" "$LAUNCH4J/lib/bin/windres"
rm -rf "$WORKDIR_EXTRACT"

log 'Building Carbon.exe'
"$JAVA_BIN" -Dlaunch4j.bindir="$LAUNCH4J/lib/bin" \
  -cp "$LAUNCH4J/lib/*" net.sf.launch4j.Main "$STAGE/launch4j.xml"
if [[ ! -s "$STAGE/Carbon.exe" ]]; then
  echo 'error: launch4j did not produce Carbon.exe' >&2
  exit 1
fi
# Both files are only build inputs; the wrapped jar lives inside Carbon.exe.
rm -f "$STAGE/boot.jar" "$STAGE/launch4j.xml"

cat > "$STAGE/README.txt" <<'EOF'
Carbon — live Minecraft mods, no restarts
=========================================

Run Carbon.exe to start the launcher. No system Java is required; a 64-bit
Temurin JRE 21 is bundled in the jre folder.

First play
----------
Choose a version and press PLAY. Carbon downloads the official Minecraft jar,
libraries and assets from Mojang (about 200 MB) and remaps them once. Later
launches start from the local cache. Sign in with Microsoft in the launcher
for skins and real multiplayer; the session is saved in
%USERPROFILE%\.carbon\session.json.

Mods
----
Use the in-game Mod store and Modules screen (or press H in game) to install,
enable, disable and update mods live. The Mods tab in this launcher also
accepts mod JARs directly. Compatible Fabric and NeoForge mods are stored in
the mods folder beside Carbon.exe.

Optional: install.ps1
---------------------
Right-click install.ps1 and choose "Run with PowerShell" to place a Carbon
shortcut on your Desktop. The ZIP is portable; extraction alone is enough.

Windows SmartScreen may warn on first run because this build is not code
signed. Choose "More info" then "Run anyway" only if you obtained Carbon from
the official release page.
EOF

cat > "$STAGE/install.ps1" <<'EOF'
$ErrorActionPreference = 'Stop'
$dir = Split-Path -Parent $MyInvocation.MyCommand.Path
$exe = Join-Path $dir 'Carbon.exe'
if (-not (Test-Path $exe)) { throw "Carbon.exe not found in $dir" }
$shell = New-Object -ComObject WScript.Shell
$desktop = [Environment]::GetFolderPath('Desktop')
$shortcut = $shell.CreateShortcut((Join-Path $desktop 'Carbon.lnk'))
$shortcut.TargetPath = $exe
$shortcut.WorkingDirectory = $dir
$shortcut.IconLocation = "$exe,0"
$shortcut.Description = 'Carbon Minecraft Launcher'
$shortcut.Save()
Write-Host "Carbon shortcut created on the Desktop."
EOF

log 'Creating distributable ZIP'
python3 - "$STAGE" "$ZIP_FILE" <<'PY'
import os
import shutil
import sys

source, target = sys.argv[1], sys.argv[2]
base_name = target[:-4] if target.endswith('.zip') else target
shutil.make_archive(base_name, 'zip', root_dir=os.path.dirname(source),
                    base_dir=os.path.basename(source))
PY

log 'Done'
du -sh "$STAGE"
ls -lh "$STAGE/Carbon.exe" "$ZIP_FILE"
printf '\nExtract %s and run Carbon.exe.\n' "$ZIP_FILE"
