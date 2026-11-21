#!/usr/bin/env bash
# Downloads the official (obfuscated) client and server jars for a Minecraft version.
# Usage: ./tools/fetch-minecraft.sh 1.21.1 ./game
set -euo pipefail

VERSION="${1:-1.21.1}"
OUT="${2:-./game}"
MANIFEST_URL="https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"

command -v curl >/dev/null || { echo "curl is required" >&2; exit 1; }
command -v python3 >/dev/null || { echo "python3 is required" >&2; exit 1; }

mkdir -p "$OUT"
echo "Fetching Mojang version manifest..."
curl -fsSL "$MANIFEST_URL" -o "$OUT/version_manifest.json"

VERSION_URL=$(python3 - "$OUT/version_manifest.json" "$VERSION" <<'PY'
import json, sys
manifest = json.load(open(sys.argv[1]))
target = sys.argv[2]
for entry in manifest["versions"]:
    if entry["id"] == target:
        print(entry["url"])
        break
else:
    raise SystemExit(f"Version {target!r} not found in Mojang manifest")
PY
)

echo "Fetching metadata for $VERSION..."
curl -fsSL "$VERSION_URL" -o "$OUT/$VERSION.json"

read -r CLIENT_URL CLIENT_SHA SERVER_URL SERVER_SHA < <(python3 - "$OUT/$VERSION.json" <<'PY'
import json, sys
data = json.load(open(sys.argv[1]))
client = data["downloads"]["client"]
server = data["downloads"]["server"]
print(client["url"], client["sha1"], server["url"], server["sha1"])
PY
)

echo "Downloading client jar..."
curl -fsSL "$CLIENT_URL" -o "$OUT/$VERSION-client-obfuscated.jar"
echo "Downloading server jar..."
curl -fsSL "$SERVER_URL" -o "$OUT/$VERSION-server-obfuscated.jar"

echo "Verifying checksums..."
echo "$CLIENT_SHA  $OUT/$VERSION-client-obfuscated.jar" | sha1sum -c -
echo "$SERVER_SHA  $OUT/$VERSION-server-obfuscated.jar" | sha1sum -c -

echo
echo "Done. Obfuscated jars are in $OUT/"
echo "Next milestone: merge them and remap to Mojang official mappings before passing"
echo "the resulting jar to Carbon with --game-jar (see docs/ROADMAP.md M1)."
