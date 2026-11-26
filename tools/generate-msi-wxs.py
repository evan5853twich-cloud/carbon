#!/usr/bin/env python3
"""Generate a WiX v5 source file from a staged Carbon Windows distribution.

The staged tree is the output of tools/build-windows-dist.sh. Every file gets a
stable component GUID derived from its relative path, so rebuilding the MSI
does not churn MSI component identities.
"""
from __future__ import annotations

import argparse
import hashlib
import uuid
from pathlib import Path
from xml.sax.saxutils import escape, quoteattr

UPGRADE_CODE = "D8A3E4F2-9B1C-4A6E-9F7A-2C5D8E1B4A11"
PRODUCT_VERSION = "0.1.0"
PRODUCT_NAME = "Carbon"
MANUFACTURER = "Evancodes"
GUID_NAMESPACE = uuid.UUID("d5f4a1c0-7e2b-4f38-9a61-0b7c2d9e4f11")


def ident(prefix: str, value: str) -> str:
    digest = hashlib.sha1(value.encode("utf-8")).hexdigest()[:12].upper()
    return f"{prefix}{digest}"


def stable_guid(value: str) -> str:
    return "{" + str(uuid.uuid5(GUID_NAMESPACE, "carbon-msi/" + value)).upper() + "}"


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("stage_dir", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()

    stage: Path = args.stage_dir.resolve()
    if not stage.is_dir():
        raise SystemExit(f"staging directory does not exist: {stage}")
    if not (stage / "Carbon.exe").is_file():
        raise SystemExit(f"Carbon.exe missing from staging directory: {stage}")
    if not (stage / "carbon.ico").is_file():
        raise SystemExit(f"carbon.ico missing from staging directory: {stage}")

    files = sorted(
        p.relative_to(stage)
        for p in stage.rglob("*")
        if p.is_file()
    )

    root: dict = {"dirs": {}, "files": []}
    for file_rel in files:
        node = root
        for part in file_rel.parts[:-1]:
            node = node["dirs"].setdefault(part, {"dirs": {}, "files": []})
        node["files"].append(file_rel.parts[-1])

    lines: list[str] = []
    add = lines.append

    def ind(level: int) -> str:
        return "  " * level

    component_ids: list[str] = []

    def emit_file(rel: str, filename: str, level: int) -> None:
        comp_id = ident("CMP_", rel)
        file_id = ident("FILE_", rel)
        component_ids.append(comp_id)
        source = "$(var.StageDir)\\" + rel.replace("/", "\\")
        is_shortcut_target = rel == "Carbon.exe"
        keypath = ' KeyPath="yes"' if is_shortcut_target else ""
        add(f'{ind(level)}<Component Id="{comp_id}" Guid="{stable_guid(rel)}">')
        add(f'{ind(level + 1)}<File Id="{file_id}" Source={quoteattr(source)}{keypath} />')
        if is_shortcut_target:
            add(
                f'{ind(level + 1)}<Shortcut Id="DesktopShortcut" Directory="DesktopFolder" '
                'Name="Carbon" Target="[INSTALLFOLDER]Carbon.exe" '
                f'WorkingDirectory="INSTALLFOLDER" Icon="CarbonIcon" />'
            )
            add(
                f'{ind(level + 1)}<Shortcut Id="StartMenuShortcut" Directory="CarbonMenuFolder" '
                'Name="Carbon" Target="[INSTALLFOLDER]Carbon.exe" '
                f'WorkingDirectory="INSTALLFOLDER" Icon="CarbonIcon" />'
            )
        add(f'{ind(level)}</Component>')

    def emit_dir(node: dict, rel: str, level: int) -> None:
        if rel:
            add(f'{ind(level)}<Directory Id="{ident("DIR_", rel)}" Name={quoteattr(Path(rel).name)}>')
        for filename in sorted(node["files"]):
            file_rel = f"{rel}/{filename}" if rel else filename
            emit_file(file_rel, filename, level + 1 if rel else level)
        for child_name in sorted(node["dirs"]):
            child_rel = f"{rel}/{child_name}" if rel else child_name
            emit_dir(node["dirs"][child_name], child_rel, level + 1 if rel else level)
        if rel:
            add(f'{ind(level)}</Directory>')

    add('<?xml version="1.0" encoding="utf-8"?>')
    add('<Wix xmlns="http://wixtoolset.org/schemas/v4/wxs">')
    add(
        f'  <Package Name="{escape(PRODUCT_NAME)}" Version="{PRODUCT_VERSION}" '
        f'Manufacturer="{escape(MANUFACTURER)}" UpgradeCode="{UPGRADE_CODE}" '
        f'Scope="perMachine" Compressed="yes">'
    )
    add('    <MediaTemplate EmbedCab="yes" CompressionLevel="high" />')
    add('    <Icon Id="CarbonIcon" SourceFile="$(var.StageDir)\\carbon.ico" />')
    add('    <Property Id="ARPPRODUCTICON" Value="CarbonIcon" />')
    add('    <MajorUpgrade DowngradeErrorMessage="A newer version of Carbon is already installed." />')
    add('    <StandardDirectory Id="ProgramFiles64Folder">')
    add('      <Directory Id="INSTALLFOLDER" Name="Carbon">')
    emit_dir(root, "", 4)
    add('      </Directory>')
    add('    </StandardDirectory>')
    add('    <StandardDirectory Id="DesktopFolder" />')
    add('    <StandardDirectory Id="ProgramMenuFolder">')
    add('      <Directory Id="CarbonMenuFolder" Name="Carbon" />')
    add('    </StandardDirectory>')
    add('    <Feature Id="Main" Title="Carbon" Level="1">')
    for comp_id in component_ids:
        add(f'      <ComponentRef Id="{comp_id}" />')
    add('    </Feature>')
    add('  </Package>')
    add('</Wix>')

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"wrote {args.output} ({len(files)} files, {len(component_ids)} components)")


if __name__ == "__main__":
    main()
