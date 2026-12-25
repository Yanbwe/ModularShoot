#!/usr/bin/env python3
"""Verify the built release artifacts before checksums, upload, or publication."""

from __future__ import annotations

import argparse
import sys
import zipfile
from pathlib import Path


def require_entries(path: Path, expected: tuple[str, ...]) -> zipfile.ZipFile:
    if not path.is_file() or path.stat().st_size == 0:
        raise SystemExit(f"::error::Missing or empty release artifact: {path}")
    archive = zipfile.ZipFile(path)
    names = set(archive.namelist())
    missing = [name for name in expected if name not in names]
    if missing:
        archive.close()
        raise SystemExit(f"::error::{path.name} is missing expected entries: {missing}")
    bad = archive.testzip()
    if bad is not None:
        archive.close()
        raise SystemExit(f"::error::{path.name} has a corrupt entry: {bad}")
    return archive


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--libs", type=Path, default=Path("build/libs"))
    args = parser.parse_args()
    version = args.version
    libs = args.libs
    main = libs / f"modularshoot-{version}.jar"
    sources = libs / f"modularshoot-{version}-sources.jar"
    javadoc = libs / f"modularshoot-{version}-javadoc.jar"

    with require_entries(main, (
            "META-INF/neoforge.mods.toml",
            "org/yanbwe/modularshoot/ModularShoot.class",
            "org/yanbwe/modularshoot/api/ModularShootAPI.class",
            "org/yanbwe/modularshoot/api/ApiResult.class",
    )) as archive:
        metadata = archive.read("META-INF/neoforge.mods.toml").decode("utf-8")
        if f'version="{version}"' not in metadata or 'modId="modularshoot"' not in metadata:
            raise SystemExit("::error::Built mod metadata does not declare modularshoot at the expected version.")
        if archive.read("org/yanbwe/modularshoot/api/ModularShootAPI.class")[:4] != b"\xca\xfe\xba\xbe":
            raise SystemExit("::error::Bundled API class is not a Java class file.")

    with require_entries(sources, (
            "org/yanbwe/modularshoot/ModularShoot.java",
            "org/yanbwe/modularshoot/api/ModularShootAPI.java",
    )) as archive:
        java_sources = [n for n in archive.namelist() if n.endswith(".java")]
        if len(java_sources) < 300:
            raise SystemExit(f"::error::Sources jar looks incomplete: only {len(java_sources)} Java files.")

    with require_entries(javadoc, (
            "index.html",
            "org/yanbwe/modularshoot/ModularShoot.html",
            "org/yanbwe/modularshoot/api/ModularShootAPI.html",
    )) as archive:
        if not any(n.startswith("org/yanbwe/modularshoot/api/") and n.endswith(".html") for n in archive.namelist()):
            raise SystemExit("::error::Javadoc jar has no public API documentation pages.")

    for path in (main, sources, javadoc):
        print(f"OK {path.name}: {path.stat().st_size} bytes")
    print(f"Distribution verified for ModularShoot {version}: mod jar, sources (api+main), and javadoc (api+main).")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
