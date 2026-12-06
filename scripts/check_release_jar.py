#!/usr/bin/env python3
"""Release gate for ModernObscureCompat jars.

This catches the 1.7.0 Forge 1.20.1 failure mode: remapJar ran with a corrupted
Loom mapping cache and silently rewrote every Minecraft type reference to an
unrelated class (GuiGraphics -> SingleQuadParticle, Font -> ShriekParticle,
PoseStack -> FrogModel, ...).  The jar still contains valid classes and the
build reports success, so "it compiled" is not enough.

Checks performed:

* Forge: the remapped jar references exactly the same Minecraft / blaze3d
  class names as the pre-remap ``-dev`` jar.  Forge production keeps Mojang
  class names and only reobfuscates members, so any class-name difference is a
  mapping-cache failure.
* Forge: SRG member names are present in the release jar, proving remapJar
  actually ran (and did not just copy the dev jar).
* Every ``@Mixin`` target declared in source is still visible in the compiled
  mixin class.
* Known bad-remap canary classes (SingleQuadParticle, ...) are absent.
* The mixin config lists only classes that exist in the jar.
* The loader metadata version matches ``--version``.
* The jar contains no sources jar.

Usage:
    python3 scripts/check_release_jar.py --loader forge --version 1.7.2
    python3 scripts/check_release_jar.py --loader fabric --version 1.7.2
"""

from __future__ import annotations

import argparse
import json
import re
import struct
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

# Classes that must never appear in a release jar.  They are the exact
# destinations produced when Loom remaps a 1.20.1 Forge jar with a mapping
# table from another Minecraft version.
BAD_CANARIES = {
    "SingleQuadParticle",
    "ShriekParticle",
    "PiglinRenderer",
    "PillagerRenderer",
    "FrogModel",
    "ChestBoatModel",
    "NetherSproutsBlock",
}

MC_PREFIXES = ("net/minecraft/", "com/mojang/")

SRG_MEMBER = re.compile(r"^[mf]_\d+_$")


def read_utf8_constants(data: bytes) -> list[str]:
    """Return every Utf8 string in a class file's constant pool."""
    if data[:4] != b"\xca\xfe\xba\xbe":
        raise ValueError("not a class file")
    count = struct.unpack(">H", data[8:10])[0]
    offset = 10
    index = 1
    strings: list[str] = []
    while index < count:
        tag = data[offset]
        offset += 1
        if tag == 1:  # Utf8
            length = struct.unpack(">H", data[offset:offset + 2])[0]
            offset += 2
            strings.append(data[offset:offset + length].decode("utf-8", "replace"))
            offset += length
        elif tag in (7, 8, 16, 19, 20):  # Class, String, MethodType, Module, Package
            offset += 2
        elif tag == 15:  # MethodHandle
            offset += 3
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18):  # int/float/refs/dynamic
            offset += 4
        elif tag in (5, 6):  # long/double take two constant-pool slots
            offset += 8
            index += 1
        else:
            raise ValueError(f"unknown constant-pool tag {tag}")
        index += 1
    return strings


def jar_classes(path: Path) -> dict[str, list[str]]:
    """Map class entry name -> its constant-pool strings."""
    classes: dict[str, list[str]] = {}
    with zipfile.ZipFile(path) as jar:
        for entry in jar.namelist():
            if entry.endswith(".class"):
                classes[entry] = read_utf8_constants(jar.read(entry))
    return classes


def mc_class_names(strings: list[str]) -> set[str]:
    names: set[str] = set()
    pattern = re.compile(
        r"(?<![A-Za-z0-9_/$])L?((?:net/minecraft|com/mojang)/[A-Za-z0-9_/$]+);?"
    )
    for value in strings:
        for match in pattern.finditer(value):
            names.add(match.group(1).rstrip(";"))
    return names


def source_mixin_targets(root: Path, loader: str) -> dict[str, str]:
    targets: dict[str, str] = {}
    dirs = [root / "common" / "src" / "main" / "java"]
    if loader != "common":
        dirs.append(root / loader / "src" / "main" / "java")
    for base in dirs:
        for path in base.rglob("Mixin*.java"):
            text = path.read_text(encoding="utf-8")
            match = re.search(
                r"@Mixin\s*(?:\(\s*(?:value\s*=\s*)?)?([A-Za-z_][\w.]*)\.class",
                text,
            )
            if match:
                targets[path.stem] = match.group(1).rsplit(".", 1)[-1]
    return targets


def find_default(root: Path, loader: str, version: str, dev: bool) -> Path:
    if loader == "forge":
        base = root / "forge" / "build"
        pattern = "*-dev.jar" if dev else f"*-{version}.jar"
        directory = base / "devlibs" if dev else base / "libs"
    elif loader == "fabric":
        base = root / "fabric" / "build"
        pattern = "*-dev.jar" if dev else f"*-{version}.jar"
        directory = base / "devlibs" if dev else base / "libs"
    else:
        base = root / "neoforge" / "build"
        pattern = "*-dev.jar" if dev else f"*-{version}.jar"
        directory = base / "devlibs" if dev else base / "libs"
    matches = sorted(directory.glob(pattern))
    if not matches:
        raise FileNotFoundError(f"no jar matching {directory / pattern}")
    return matches[0]


def fail(message: str) -> None:
    print(f"FAIL: {message}", file=sys.stderr)
    raise SystemExit(1)


def check_version(jar_path: Path, loader: str, version: str) -> None:
    with zipfile.ZipFile(jar_path) as jar:
        if loader in ("forge", "neoforge"):
            metadata = "META-INF/mods.toml" if loader == "forge" else "META-INF/neoforge.mods.toml"
            if metadata not in jar.namelist():
                fail(f"{jar_path.name} is missing {metadata}")
            text = jar.read(metadata).decode("utf-8")
            match = re.search(r'(?m)^\s*version\s*=\s*"([^"]+)"', text)
            if not match:
                fail(f"could not read version from {metadata}")
            actual = match.group(1)
        else:
            if "fabric.mod.json" not in jar.namelist():
                fail(f"{jar_path.name} is missing fabric.mod.json")
            actual = json.loads(jar.read("fabric.mod.json"))["version"]
    if actual != version:
        fail(f"metadata version is {actual!r}, expected {version!r}")


def check_mixin_config(jar_path: Path, classes: dict[str, list[str]]) -> None:
    with zipfile.ZipFile(jar_path) as jar:
        configs = [n for n in jar.namelist() if n.endswith(".mixins.json")]
        if not configs:
            fail(f"{jar_path.name} has no mixins.json")
        for config_name in configs:
            config = json.loads(jar.read(config_name))
            package = config["package"].replace(".", "/")
            for mixin in config.get("client", []) + config.get("mixins", []):
                entry = f"{package}/{mixin}.class"
                if entry not in classes:
                    fail(f"{config_name} lists {mixin}, but {entry} is not in the jar")


def check_source_targets(
    root: Path, loader: str, classes: dict[str, list[str]], skip: bool
) -> None:
    if skip:
        return
    targets = source_mixin_targets(root, loader)
    for mixin, target in sorted(targets.items()):
        entry = f"dev/waterfrog/modernobscurecompat/mixin/{mixin}.class"
        if entry not in classes:
            fail(f"source declares {mixin}, but {entry} is not in the jar")
        if not any(target in value for value in classes[entry]):
            # The target is usually a package-qualified Utf8 string; a simple-name
            # substring check is enough to catch the 1.7.0 rewrite.
            fail(
                f"{mixin} no longer references its @Mixin target {target!r}; "
                "the jar was remapped with a corrupted mapping table"
            )


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--loader", choices=("forge", "fabric", "neoforge"), required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--release", type=Path)
    parser.add_argument("--dev", type=Path)
    parser.add_argument("--root", type=Path, default=ROOT)
    args = parser.parse_args()

    root = args.root.resolve()
    release = args.release or find_default(root, args.loader, args.version, dev=False)
    release = release.resolve()
    if not release.is_file():
        fail(f"release jar not found: {release}")
    if "sources" in release.name:
        fail(f"{release.name} is a sources jar")

    check_version(release, args.loader, args.version)
    classes = jar_classes(release)
    if not classes:
        fail(f"{release.name} contains no classes")
    check_mixin_config(release, classes)

    release_mc: set[str] = set()
    for strings in classes.values():
        release_mc |= mc_class_names(strings)

    for name in sorted(release_mc):
        simple = name.rsplit("/", 1)[-1].split("$")[0]
        if simple in BAD_CANARIES:
            fail(
                f"{release.name} references {name} -- a known bad-remap canary. "
                "Delete ~/.gradle/caches/fabric-loom/<mc-version> and rebuild."
            )

    check_source_targets(
        root,
        args.loader,
        classes,
        skip=args.loader != "forge",
    )

    if args.loader == "forge":
        srg_count = 0
        for entry, strings in classes.items():
            if "/mixin/" in entry:
                continue
            srg_count += sum(1 for value in strings if SRG_MEMBER.match(value))
        if srg_count == 0:
            fail(
                f"{release.name} contains no SRG member names; remapJar did not run "
                "(or ran with a broken mapping)."
            )

        dev = args.dev or find_default(root, args.loader, args.version, dev=True)
        dev = dev.resolve()
        if not dev.is_file():
            fail(f"dev jar not found: {dev}")
        dev_classes = jar_classes(dev)
        dev_mc: set[str] = set()
        for strings in dev_classes.values():
            dev_mc |= mc_class_names(strings)

        missing = sorted(dev_mc - release_mc)
        extra = sorted(release_mc - dev_mc)
        if missing or extra:
            detail = []
            if missing:
                detail.append("missing from release: " + ", ".join(missing[:8]))
            if extra:
                detail.append("unexpected in release: " + ", ".join(extra[:8]))
            fail(
                "Minecraft class references differ between the dev and release jars "
                f"({'; '.join(detail)}). remapJar used a corrupted mapping table."
            )

    print(f"OK: {release.name} ({len(classes)} classes, version {args.version})")


if __name__ == "__main__":
    main()
