#!/usr/bin/env python3
"""Reject private documents, workflow codes, and placeholder links in public sources.

Scans the Java sources that feed the published Javadoc (src/api/java and
src/main/java). Private document names and paths are rejected anywhere in the
file, including string literals; workflow/review codes and placeholder links are
checked in comments and Javadoc. Semantic link resolution is enforced by the
Gradle javadoc task, which fails on any unresolved {@link} reference.

Exit code 0 means clean, 1 means at least one finding, 2 means a usage error.
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE_DIRS = (Path("src/api/java"), Path("src/main/java"))

# High-confidence private-document references. Checked in the whole file.
PRIVATE_TEXT = [
    ("private docs path", re.compile(r"(?<![A-Za-z0-9_])(?:docs/|private-docs(?:/|\b)|\.agent-teams(?:/|\b))")),
    ("private document name", re.compile(r"深度审查与重构方案|实施记录|设计文档|设计规格|设计决策|设计草案|设计稿|设计说明|设计契约")),
]

# Process/review codes and private workflow wording. Checked in comments only.
COMMENT_RULES = [
    ("workflow/review code", re.compile(r"(?<![A-Za-z0-9_])(?:WP|RQ|CA|API|DX|PX|W|M|K|D|S|P|R|E|O|A)-?\d+(?![A-Za-z0-9_])")),
    ("internal subsystem number", re.compile(r"系统[一二三四五六七八九十0-9]+|机制[一二三四五六七八九十0-9]+")),
    ("private workflow wording", re.compile(r"审查|复核|路线图|里程碑|任务说明|计划步骤|阶段\s*\d|任务\s*\d")),
    ("private design reference", re.compile(r"\b(?:design|review)\s+(?:doc(?:ument)?|spec|decision|contract|batch|finding)s?\b", re.IGNORECASE)),
    ("private workflow wording", re.compile(r"\b(?:private\s+docs?|internal\s+(?:design|review)|work\s+package|finding\s+code|known\s+cleanup)\b", re.IGNORECASE)),
    ("line-number citation", re.compile(r"\bline\s+\d+\b", re.IGNORECASE)),
    ("empty/placeholder link", re.compile(r"\{@link(?:plain)?\s*#?\s*\}")),
    ("placeholder link target", re.compile(r"\{@link(?:plain)?\s+[^}\n]*(?:TODO|TBD|FIXME|\?\?|…|\.\.\.)[^}\n]*\}")),
]


def java_comments(source: str):
    """Yield (line_number, comment_text) for Java line and block comments."""
    i = 0
    n = len(source)
    line = 1
    state = "normal"
    start = 0
    start_line = 1
    while i < n:
        c = source[i]
        nxt = source[i + 1] if i + 1 < n else ""
        if state == "normal":
            if c == "/" and nxt == "/":
                state = "line"
                start = i
                start_line = line
                i += 2
                continue
            if c == "/" and nxt == "*":
                state = "block"
                start = i
                start_line = line
                i += 2
                continue
            if source.startswith('"""', i):
                state = "textblock"
                i += 3
                continue
            if c == '"':
                state = "string"
            elif c == "'":
                state = "char"
        elif state == "line":
            if c == "\n":
                yield start_line, source[start:i]
                state = "normal"
                line += 1
                i += 1
                continue
        elif state == "block":
            if c == "*" and nxt == "/":
                yield start_line, source[start:i + 2]
                state = "normal"
                line += source.count("\n", start, i + 2)
                i += 2
                continue
        elif state == "string":
            if c == "\\":
                i += 2
                continue
            if c == '"' or c == "\n":
                state = "normal"
        elif state == "char":
            if c == "\\":
                i += 2
                continue
            if c == "'" or c == "\n":
                state = "normal"
        elif state == "textblock":
            if c == "\\":
                i += 2
                continue
            if source.startswith('"""', i):
                state = "normal"
                i += 3
                continue
        if c == "\n":
            line += 1
        i += 1
    if state in ("line", "block"):
        yield start_line, source[start:n]


def scan(root: Path):
    findings = []
    files = []
    for rel in SOURCE_DIRS:
        base = root / rel
        if not base.is_dir():
            findings.append((str(rel), 0, "missing source directory"))
            continue
        files.extend(sorted(base.rglob("*.java")))
    if not files:
        findings.append(("src", 0, "no Java sources found"))
    for path in files:
        text = path.read_text(encoding="utf-8")
        rel = path.relative_to(root).as_posix()
        for label, rx in PRIVATE_TEXT:
            for m in rx.finditer(text):
                line = text.count("\n", 0, m.start()) + 1
                findings.append((rel, line, f"{label}: {m.group(0)!r}"))
        for start_line, comment in java_comments(text):
            for offset, line_text in enumerate(comment.splitlines()):
                for label, rx in COMMENT_RULES:
                    for m in rx.finditer(line_text):
                        findings.append((rel, start_line + offset, f"{label}: {m.group(0)!r}"))
    return files, findings


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT, help="repository root (defaults to this checkout)")
    args = parser.parse_args()
    root = args.root.resolve()
    files, findings = scan(root)
    if findings:
        for rel, line, message in findings:
            print(f"::error file={rel},line={line}::{message}" if line else f"::error file={rel}::{message}")
        print(f"Public documentation gate failed: {len(findings)} finding(s) in {len(files)} source file(s).", file=sys.stderr)
        return 1
    print(f"Public documentation gate passed: scanned {len(files)} Java sources.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
