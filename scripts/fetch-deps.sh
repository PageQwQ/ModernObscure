#!/usr/bin/env bash
# Download the exact build dependencies from their official Modrinth files.
#
# Obscure Tooltips and Fragmentum are OML-licensed and must not be
# redistributed with this repository. This script keeps a local `libs/`
# populated so `./gradlew build` works without committing them.
set -euo pipefail

cd "$(dirname "$0")/.."
lib_dir="libs"
mkdir -p "$lib_dir"

download() {
    local name="$1"
    local url="$2"
    local sha512="$3"
    local target="$lib_dir/$name"

    if [ -f "$target" ] && verify "$target" "$sha512"; then
        echo "ok: $name"
        return
    fi

    echo "fetching: $name"
    local tmp
    tmp="$(mktemp "${TMPDIR:-/tmp}/modernobscure-dep.XXXXXX")"
    trap 'rm -f "$tmp"' RETURN

    curl --fail --location --silent --show-error \
        --retry 3 --retry-delay 2 --connect-timeout 20 \
        --output "$tmp" "$url"

    if ! verify "$tmp" "$sha512"; then
        echo "error: SHA-512 mismatch for $name" >&2
        rm -f "$tmp"
        exit 1
    fi

    mv "$tmp" "$target"
    trap - RETURN
}

verify() {
    local file="$1"
    local expected="$2"
    if command -v sha512sum >/dev/null 2>&1; then
        printf '%s  %s\n' "$expected" "$file" | sha512sum --check --status -
    else
        printf '%s  %s\n' "$expected" "$file" | shasum -a 512 --check --status -
    fi
}

download \
    "obscure_tooltips-fabric-1.21.1-4.2.5.jar" \
    "https://cdn.modrinth.com/data/5vetjDBY/versions/o7tdcAy7/obscure_tooltips-fabric-1.21.1-4.2.5.jar" \
    "361fd88ee5af6b60c3e539a81726ed6f54cbe14079b7efac1247f629ed5f264460870aa4828917f2614579e7da090afd90375e49ed03b7471c0270f41fae1cfb"

download \
    "obscure_tooltips-neoforge-1.21.1-4.2.5.jar" \
    "https://cdn.modrinth.com/data/5vetjDBY/versions/Yo2oNdw1/obscure_tooltips-neoforge-1.21.1-4.2.5.jar" \
    "08c4259ff4ad3af1d146581f9cd30ac403c5e2cc410ed685f0a32227062a40363986b9c8af46423dce3240d417b9d8e139cbee1117d8eb50b1da7e0877815fa5"

download \
    "fragmentum-fabric-1.21.1-5.0.0.jar" \
    "https://cdn.modrinth.com/data/49C5QgTK/versions/kvxNubYR/fragmentum-5.0.0%2B1.21.1-fabric.jar" \
    "b652b4081dd4c567ae158e05b84aeeadf0df76e84e469aca6acf5ab64cb875ea9901290099845c373bfda1662d048093ed89695ffc6e78c713593949304986e4"

download \
    "fragmentum-neoforge-1.21.1-5.0.0.jar" \
    "https://cdn.modrinth.com/data/49C5QgTK/versions/fbGohly4/fragmentum-5.0.0%2B1.21.1-neoforge.jar" \
    "db7f71f4deb5dfec7141a86803bc38af9e21ee7c831ac56b3e9b1a73300e7fdcd37ebb7d836a6ed1b7219479d552a68427d318373bd534e0419faa8cc1e702af"

echo "all build dependencies are ready in $lib_dir/"
