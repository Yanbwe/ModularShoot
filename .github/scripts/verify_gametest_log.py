#!/usr/bin/env python3
"""Verify a runGameTestServer console log proves tests actually ran and passed.

Gradle exit status alone is not enough: a misconfigured server may exit
successfully without running a required test. This check requires the Gradle
success marker, a positive GameTest completion count, and the matching
"All N required tests passed" line.
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

COMPLETE = re.compile(r"\b(\d+) GAME TESTS COMPLETE IN\b")
PASSED = re.compile(r"\bAll (\d+) required tests passed\b")
FAILED = re.compile(r"\b(\d+) (?:required tests failed|tests failed)\b")
BUILD_OK = re.compile(r"^BUILD SUCCESSFUL in ", re.MULTILINE)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    args = parser.parse_args()
    if not args.log.is_file():
        print(f"::error::GameTest console log not found: {args.log}", file=sys.stderr)
        return 1
    text = args.log.read_text(encoding="utf-8", errors="replace")
    if not BUILD_OK.search(text):
        print("::error::GameTest log has no 'BUILD SUCCESSFUL' marker.", file=sys.stderr)
        return 1
    completed = [int(n) for n in COMPLETE.findall(text)]
    passed = [int(n) for n in PASSED.findall(text)]
    failed = [int(n) for n in FAILED.findall(text)]
    if len(completed) != 1 or completed[0] <= 0:
        print(f"::error::Expected exactly one positive GameTest completion summary, found {completed}.", file=sys.stderr)
        return 1
    if len(passed) != 1 or passed[0] <= 0:
        print(f"::error::Expected exactly one positive 'All N required tests passed' summary, found {passed}.", file=sys.stderr)
        return 1
    if failed and any(n > 0 for n in failed):
        print(f"::error::GameTest log reports failures: {failed}.", file=sys.stderr)
        return 1
    if completed[0] != passed[0]:
        print(f"::error::GameTest completion count {completed[0]} does not match passed count {passed[0]}.", file=sys.stderr)
        return 1
    print(f"GameTest evidence OK: {passed[0]} tests completed and all {passed[0]} required tests passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
