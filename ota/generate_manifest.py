#!/usr/bin/env python3
"""Generate or update the Bop OTA manifest from a built APK.

Example:
    python3 ota/generate_manifest.py \
        --apk android/app/build/outputs/apk/release/app-release.apk \
        --version-code 4 \
        --version-name 0.4.0 \
        --apk-url https://updates.example.com/bop-0.4.0.apk \
        --notes-file RELEASE_NOTES.txt \
        --output ota/manifest.json
"""

from __future__ import annotations

import argparse
import datetime
import hashlib
import json
import os
import sys
from pathlib import Path


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def read_notes(path: Path | None) -> list[str]:
    if path is None:
        return []
    lines: list[str] = []
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip().lstrip("-*").strip()
        if line and not line.startswith("#"):
            lines.append(line)
    return lines[:40]


def load_existing(path: Path) -> dict:
    if not path.exists():
        return {"schema": 1, "releases": []}
    with path.open(encoding="utf-8") as handle:
        data = json.load(handle)
    if data.get("schema") != 1:
        raise SystemExit(f"{path} uses unsupported schema {data.get('schema')!r}")
    return data


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--version-code", required=True, type=int)
    parser.add_argument("--version-name", required=True)
    parser.add_argument("--apk-url", required=True)
    parser.add_argument("--notes-file", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--published-at", default=datetime.date.today().isoformat())
    parser.add_argument("--min-sdk", type=int, default=26)
    parser.add_argument("--mandatory", action="store_true")
    parser.add_argument(
        "--allow-insecure-url",
        action="store_true",
        help="Allow an http:// URL. Only useful for local emulator testing.",
    )
    args = parser.parse_args()

    if args.version_code <= 0:
        raise SystemExit("--version-code must be positive")
    if not args.version_name.strip():
        raise SystemExit("--version-name must not be empty")
    if not args.apk.is_file():
        raise SystemExit(f"APK not found: {args.apk}")
    if args.allow_insecure_url:
        if not args.apk_url.startswith(("http://", "https://")):
            raise SystemExit("--apk-url must be an http(s) URL")
    elif not args.apk_url.startswith("https://"):
        raise SystemExit("--apk-url must use HTTPS (or pass --allow-insecure-url for local tests)")

    release = {
        "versionCode": args.version_code,
        "versionName": args.version_name.strip(),
        "apkUrl": args.apk_url,
        "sha256": sha256(args.apk),
        "sizeBytes": args.apk.stat().st_size,
        "minSdk": args.min_sdk,
        "publishedAt": args.published_at,
        "mandatory": args.mandatory,
        "changelog": read_notes(args.notes_file),
    }

    existing = load_existing(args.output)
    previous_release = existing.get("latest") or {}
    previous_latest = previous_release.get("versionCode")
    history = [
        item
        for item in existing.get("releases", [])
        if item.get("versionCode") not in {args.version_code, previous_latest}
    ]
    if previous_release and previous_latest != args.version_code:
        history.append(previous_release)
    history.sort(key=lambda item: item.get("versionCode", 0), reverse=True)

    manifest = {
        "schema": 1,
        "latest": release,
        "releases": history[:20],
    }

    args.output.parent.mkdir(parents=True, exist_ok=True)
    temporary = args.output.with_suffix(args.output.suffix + ".tmp")
    temporary.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    os.replace(temporary, args.output)

    print(f"Wrote {args.output}")
    print(f"  version {release['versionName']} ({release['versionCode']})")
    print(f"  sha256  {release['sha256']}")
    print(f"  size    {release['sizeBytes']} bytes")
    return 0


if __name__ == "__main__":
    sys.exit(main())
