#!/usr/bin/env python3
"""Prepare a named, launchable Minecraft jar + libraries for Carbon.

Usage:
  prepare_game.py --version 1.21.1 --game-dir ./game --os linux \
      --java /path/to/java \
      --tiny-remapper /path/to/tiny-remapper-fat.jar \
      --yarn /path/to/yarn-v2.jar \
      --intermediary /path/to/intermediary-v2.jar
"""
import argparse
import json
import os
import shutil
import subprocess
import sys
import urllib.request
import zipfile
from pathlib import Path

MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"


def download(url: str, target: Path, quiet: bool = False) -> None:
    if target.exists() and target.stat().st_size > 0:
        return
    target.parent.mkdir(parents=True, exist_ok=True)
    if not quiet:
        print(f"  downloading {target.name}")
    with urllib.request.urlopen(url, timeout=120) as response, target.open("wb") as out:
        shutil.copyfileobj(response, out)


def rules_allow(rules, os_name: str) -> bool:
    if not rules:
        return True
    allowed = False
    for rule in rules:
        match = True
        if "os" in rule:
            name = rule["os"].get("name")
            if name and name != os_name:
                match = False
        if match:
            allowed = rule.get("action") == "allow"
    return allowed


def merge_jars(client: Path, server: Path, target: Path) -> None:
    print("  merging client + server classes")
    with zipfile.ZipFile(client) as a, zipfile.ZipFile(server) as b, \
            zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as out:
        for archive in (a, b):
            for entry in archive.infolist():
                name = entry.filename
                if name.startswith("META-INF/") and name.endswith((".SF", ".RSA", ".DSA")):
                    continue
                if name in out.namelist():
                    continue
                out.writestr(entry, archive.read(name))


def extract_mapping(source: Path, member: str, target: Path) -> None:
    with zipfile.ZipFile(source) as archive:
        target.write_bytes(archive.read(member))


def patch_missing_inner_classes(mapping: Path, jar: Path) -> None:
    """Yarn omits some anonymous classes; recreate their inner-class names.

    Without this, classes such as class_9135$3 stay in net/minecraft/ while
    their outer class moves to net/minecraft/network/codec/, causing
    IllegalAccessError at runtime.
    """
    lines = mapping.read_text().splitlines()
    class_lines = [line for line in lines if line.startswith("c\t")]
    known = {}
    for line in class_lines:
        parts = line.split("\t")
        if len(parts) >= 3:
            known[parts[1]] = parts[2]

    with zipfile.ZipFile(jar) as archive:
        jar_classes = [name[:-6] for name in archive.namelist()
                       if name.endswith(".class")]

    additions = []
    for name in jar_classes:
        if "$" not in name or name in known:
            continue
        base = name.split("$", 1)[0]
        if base in known:
            additions.append(f"c\t{name}\t{known[base]}{name[len(base):]}")

    if not additions:
        return
    print(f"  restoring {len(additions)} unmapped inner classes")
    first_member = next((i for i, line in enumerate(lines) if line.startswith("\t")), len(lines))
    lines[first_member:first_member] = additions
    mapping.write_text("\n".join(lines) + "\n")


def remap(java: str, remapper: Path, source: Path, target: Path,
          mappings: Path, from_ns: str, to_ns: str, classpath: list[Path],
          propagate_private: bool = False) -> None:
    command = [java, "-jar", str(remapper), str(source), str(target),
               str(mappings), from_ns, to_ns]
    if propagate_private:
        command.append("--propagatePrivate")
    command += [str(path) for path in classpath]
    target.unlink(missing_ok=True)
    print(f"  remapping {from_ns} -> {to_ns}")
    subprocess.run(command, check=True)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--version", default="1.21.1")
    parser.add_argument("--game-dir", default="./game")
    parser.add_argument("--os", default="linux", choices=["linux", "windows", "osx"])
    parser.add_argument("--java", required=True)
    parser.add_argument("--tiny-remapper", required=True)
    parser.add_argument("--yarn", default=None, help="unused, kept for old scripts")
    parser.add_argument("--intermediary", default=None, help="unused, kept for old scripts")
    args = parser.parse_args()

    game = Path(args.game_dir).resolve()
    game.mkdir(parents=True, exist_ok=True)
    libs = game / "libs"
    libs.mkdir(exist_ok=True)
    mappings_dir = game / "mappings"
    mappings_dir.mkdir(exist_ok=True)

    print(f"[1/6] Mojang metadata for {args.version}")
    manifest_path = game / "version_manifest.json"
    download(MANIFEST, manifest_path)
    version_url = next(v["url"] for v in json.loads(manifest_path.read_text())["versions"]
                       if v["id"] == args.version)
    version_json_path = game / f"{args.version}.json"
    download(version_url, version_json_path)
    version = json.loads(version_json_path.read_text())

    print("[2/6] Obfuscated jars")
    client_obf = game / f"{args.version}-client-obfuscated.jar"
    server_obf = game / f"{args.version}-server-obfuscated.jar"
    download(version["downloads"]["client"]["url"], client_obf)
    download(version["downloads"]["server"]["url"], server_obf)

    print("[3/6] Merge and remap with Mojang official mappings")
    merged_obf = game / f"{args.version}-merged-obfuscated.jar"
    merge_jars(client_obf, server_obf, merged_obf)

    client_map = game / f"{args.version}-client.txt"
    server_map = game / f"{args.version}-server.txt"
    download(version["downloads"]["client_mappings"]["url"], client_map)
    download(version["downloads"]["server_mappings"]["url"], server_map)
    mojang_map = mappings_dir / "mojang.tiny"
    subprocess.run([
        sys.executable, str(Path(__file__).with_name("mojang_to_tiny.py")),
        "--client", str(client_map), "--server", str(server_map),
        "--output", str(mojang_map),
    ], check=True)
    patch_missing_inner_classes(mojang_map, merged_obf)

    named = game / f"{args.version}-named.jar"
    remap(args.java, Path(args.tiny_remapper), merged_obf, named,
          mojang_map, "official", "named", [])

    print(f"[4/6] Libraries for {args.os}")
    classpath: list[Path] = []
    for library in version.get("libraries", []):
        if not rules_allow(library.get("rules"), args.os):
            continue
        downloads = library.get("downloads", {})
        artifact = downloads.get("artifact")
        if artifact:
            target = libs / artifact["path"]
            download(artifact["url"], target)
            classpath.append(target)
        natives = library.get("natives", {})
        classifier = natives.get(args.os)
        if classifier and classifier in downloads.get("classifiers", {}):
            native = downloads["classifiers"][classifier]
            target = libs / native["path"]
            download(native["url"], target)
            classpath.append(target)

    (game / "classpath.txt").write_text(
        "\n".join(str(path) for path in classpath) + "\n")

    print("[5/6] Asset objects")
    asset_index_id = version["assetIndex"]["id"]
    assets_dir = game / "assets"
    indexes_dir = assets_dir / "indexes"
    objects_dir = assets_dir / "objects"
    index_path = indexes_dir / f"{asset_index_id}.json"
    download(version["assetIndex"]["url"], index_path)
    objects = json.loads(index_path.read_text())["objects"]
    missing = 0
    for name, info in objects.items():
        hash_value = info["hash"]
        target = objects_dir / hash_value[:2] / hash_value
        if target.exists() and target.stat().st_size == info["size"]:
            continue
        url = f"https://resources.download.minecraft.net/{hash_value[:2]}/{hash_value}"
        try:
            download(url, target, quiet=True)
            missing += 1
        except Exception as exc:
            print(f"  warning: failed to download {name}: {exc}")
    print(f"  {len(objects)} assets verified, {missing} downloaded")

    print(f"[6/6] Done. Named jar: {named}")
    print(f"        Libraries: {len(classpath)} jars listed in {game / 'classpath.txt'}")
    print(f"        Launch with: --game-jar {named}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
