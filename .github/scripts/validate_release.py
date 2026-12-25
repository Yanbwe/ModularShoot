#!/usr/bin/env python3
"""Validate that a release tag, gradle.properties, and both changelogs agree.

The release workflow passes the pushed tag as RELEASE_TAG. The script never
rewrites project files: the tag must match the version already committed in
gradle.properties, and both changelogs must open with that same version.
When GITHUB_OUTPUT is set, the validated version and tag are exported there.
"""

from __future__ import annotations

import argparse
import os
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SEMVER = re.compile(r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$")
HEADING = re.compile(r"^## \[([^\]]+)\](?: - (\d{4}-\d{2}-\d{2}))?$")


def fail(message: str) -> int:
    print(f"::error::{message}", file=sys.stderr)
    return 1


def read_properties(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or line.startswith("!"):
            continue
        if "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip()] = value.strip()
    return values


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT)
    parser.add_argument("--tag", default=os.environ.get("RELEASE_TAG") or os.environ.get("GITHUB_REF_NAME"))
    args = parser.parse_args()
    root = args.root.resolve()
    tag = (args.tag or "").strip()
    if not tag:
        return fail("No release tag supplied (set RELEASE_TAG or pass --tag).")
    if not tag.startswith("v"):
        return fail(f"Release tag must start with 'v': {tag!r}")
    tag_version = tag[1:]
    if not SEMVER.fullmatch(tag_version):
        return fail(f"Release tag is not a semantic version: {tag!r}")

    props = read_properties(root / "gradle.properties")
    version = props.get("mod_version", "")
    if not version:
        return fail("gradle.properties does not define mod_version.")
    if version != tag_version:
        return fail(f"Tag {tag!r} does not match gradle.properties mod_version={version!r}.")

    for name in ("CHANGELOG.md", "CHANGELOG_EN.md"):
        path = root / name
        if not path.is_file():
            return fail(f"Missing changelog: {name}")
        headings = []
        for lineno, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            m = HEADING.match(line)
            if m:
                headings.append((lineno, m.group(1), line))
        if not headings:
            return fail(f"{name} has no '## [version] - YYYY-MM-DD' headings.")
        lineno, first_version, first_line = headings[0]
        if first_version != version:
            return fail(f"{name}:{lineno} opens with [{first_version}], expected [{version}].")
        matches = [h for h in headings if h[1] == version]
        if len(matches) != 1:
            return fail(f"{name} must contain exactly one heading for [{version}], found {len(matches)}.")
        if not HEADING.match(first_line).group(2):
            return fail(f"{name}:{lineno} must use '## [{version}] - YYYY-MM-DD'.")
        print(f"Changelog {name}: [{version}] is the current entry.")

    print(f"Release metadata OK: tag={tag}, mod_version={version}, changelogs in sync.")
    github_output = os.environ.get("GITHUB_OUTPUT")
    if github_output:
        with open(github_output, "a", encoding="utf-8", newline="\n") as out:
            out.write(f"version={version}\n")
            out.write(f"tag={tag}\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
