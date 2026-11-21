#!/usr/bin/env python3
"""Convert Mojang official mappings (client.txt + server.txt) to tiny v2.

Mojang files map *named -> obfuscated* and include line numbers plus source
level types. Tiny needs *obfuscated -> named* with JVM descriptors, so we swap
the direction, translate types through the class map, and use JVM internal
names ('/' separators, '$' for inner classes) throughout.
"""
import argparse
import re
import sys
from pathlib import Path

PRIMITIVES = {
    "void": "V", "boolean": "Z", "byte": "B", "char": "C", "short": "S",
    "int": "I", "long": "J", "float": "F", "double": "D",
}
METHOD_RE = re.compile(r"^(?:\d+:\d+:)?(.*?)\s+([\w$<>]+)\((.*)\)$")


def internal(name: str) -> str:
    return name.strip().replace(".", "/")


def read_lines(path: Path):
    for raw in path.read_text(errors="replace").splitlines():
        if not raw.strip() or raw.lstrip().startswith("#") or " -> " not in raw:
            continue
        left, right = raw.split(" -> ", 1)
        yield raw.startswith(" "), left.strip(), right.strip()


def descriptor(type_name: str, class_map: dict) -> str:
    type_name = type_name.strip()
    array_depth = 0
    while type_name.endswith("[]"):
        type_name = type_name[:-2]
        array_depth += 1
    if type_name in PRIMITIVES:
        base = PRIMITIVES[type_name]
    else:
        base = "L" + class_map.get(internal(type_name), internal(type_name)) + ";"
    return "[" * array_depth + base


def parse(path: Path, class_map: dict, classes: dict, members: dict) -> None:
    current = None
    for is_member, left, right in read_lines(path):
        if not is_member:
            named = internal(left)
            obf = internal(right.rstrip(":"))
            class_map[named] = obf
            current = obf
            classes.setdefault(obf, named)
            continue
        if current is None:
            continue

        match = METHOD_RE.match(left)
        if match:
            return_type, method_name, params = match.groups()
            parameter_types = [p for p in params.split(",") if p.strip()]
            desc = "(" + "".join(descriptor(p, class_map) for p in parameter_types) + ")" \
                   + descriptor(return_type, class_map)
            members.setdefault(current, {}).setdefault("m", {})[(right, desc)] = method_name
            continue

        field_parts = left.rsplit(" ", 1)
        if len(field_parts) == 2:
            field_type, field_name = field_parts
            desc = descriptor(field_type, class_map)
            members.setdefault(current, {}).setdefault("f", {})[(right, desc)] = field_name


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--client", required=True)
    parser.add_argument("--server", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()

    paths = (Path(args.client), Path(args.server))
    class_map: dict[str, str] = {}
    for path in paths:
        for is_member, left, right in read_lines(path):
            if not is_member:
                class_map[internal(left)] = internal(right.rstrip(":"))

    classes: dict[str, str] = {}
    members: dict[str, dict[str, dict[tuple, str]]] = {}
    for path in paths:
        parse(path, class_map, classes, members)

    lines = ["tiny\t2\t0\tofficial\tnamed"]
    for obf, named in sorted(classes.items()):
        lines.append(f"c\t{obf}\t{named}")
        own = members.get(obf, {})
        for kind, letter in (("f", "f"), ("m", "m")):
            for (member_obf, desc), member_named in sorted(own.get(kind, {}).items()):
                lines.append(f"\t{letter}\t{desc}\t{member_obf}\t{member_named}")
    Path(args.output).write_text("\n".join(lines) + "\n")
    total = sum(len(v) for owner in members.values() for v in owner.values())
    print(f"wrote {len(classes)} classes and {total} members to {args.output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
