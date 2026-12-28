#!/usr/bin/env python3
"""Every commit sha cited in a tracked file must resolve, or be listed with a reason.

A sha in a comment or a document is a claim that something can be looked up. When it cannot,
the reader is told the record exists and cannot find it, and the file reads as careful while
being uncheckable (#176). The instance that produced this check: `Planner.kt` cited `ce7a737`,
the branch head of the change merged as #163, which was squashed into main as `f87ce07`, so
the citation resolved nowhere.

Any rebase, squash or amend kills a sha citation silently, and this repository squashes pull
request branches as a matter of course. So: cite a pull request number, or cite a sha you have
verified resolves from a fresh clone and say what it is.

What this covers and what it cannot: tracked files only. A commit message that names a dead sha
cannot be edited without rewriting history, so it is out of scope by nature rather than by
omission.

    python3 cited_shas.py            # report and exit 1 on an unresolved citation
    python3 cited_shas.py --list     # print every token that resolves, for the record

Exit codes: 0 every citation resolves or is allowed, 1 one does not, 2 git is unavailable.
"""
import argparse
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402  (beside this file; resolves the tree from here)

ROOT = paths.ROOT
ALLOW = os.path.join(HERE, "cited-shas-allowlist.txt")

# 7 to 40 lower-case hex characters, bounded by something that is not hex or a word character.
# Upper-case is excluded on purpose: this repository's shas are lower-case, and an upper-case
# run is far more often a checksum or an identifier than a commit.
SHA = re.compile(r"(?<![0-9a-fA-F])([0-9a-f]{7,40})(?![0-9a-fA-F])")
SUFFIXES = (".md", ".kt")


def tracked_files():
    done = subprocess.run(["git", "ls-files"], cwd=ROOT, capture_output=True, text=True)
    if done.returncode != 0:
        raise SystemExit(2)
    return [line for line in done.stdout.splitlines() if line.endswith(SUFFIXES)]


def resolves(token):
    done = subprocess.run(
        ["git", "cat-file", "-e", token + "^{commit}"], cwd=ROOT, capture_output=True, text=True
    )
    return done.returncode == 0


def allowlist():
    """Tokens excused by line, each with a reason. One `token  reason` per line."""
    if not os.path.exists(ALLOW):
        return {}
    out = {}
    with open(ALLOW, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            token, _, reason = line.partition("  ")
            out[token.strip()] = reason.strip()
    return out


def main() -> int:
    ap = argparse.ArgumentParser(description="Check that cited commit shas resolve.")
    ap.add_argument("--list", action="store_true", help="print every token that resolves")
    args = ap.parse_args()

    allowed = allowlist()
    unresolved = []
    checked = 0
    seen = set()
    for relative in tracked_files():
        path = os.path.join(ROOT, relative)
        try:
            with open(path, encoding="utf-8") as f:
                lines = f.read().splitlines()
        except (OSError, UnicodeDecodeError):
            continue
        for number, line in enumerate(lines, start=1):
            for token in SHA.findall(line):
                if token in seen or token in allowed:
                    continue
                seen.add(token)
                checked += 1
                if resolves(token):
                    if args.list:
                        print(f"ok   {token}  {relative}:{number}")
                    continue
                unresolved.append((relative, number, token))

    for relative, number, token in unresolved:
        print(f"FAIL: {relative}:{number} cites {token}, which is not a commit in this repository")
    if unresolved:
        print(
            f"\n{len(unresolved)} citation(s) resolve nowhere, of {checked} checked. A squash, "
            "rebase or amend kills a sha silently: cite the pull request number instead, or cite a "
            "sha you have checked from a fresh clone and say what it is. If the token is not a "
            "commit at all, add it to protocols/tests/cited-shas-allowlist.txt with the reason."
        )
        return 1
    print(f"ok: {checked} cited sha(s) resolve, or are allowed with a reason")
    return 0


if __name__ == "__main__":
    sys.exit(main())
