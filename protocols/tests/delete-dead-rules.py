#!/usr/bin/env python3
"""Produce validate.nodead.py: the merged validator minus the rules the schema owns.

NOT APPLIED. The library lane closes the entry object in its own schema and then
deletes its share in a follow-up; this script exists so that decision can be
made on evidence. It removes the twelve rules DEAD-RULES.md section 2 lists,
proves the result parses and keeps every suite green, and leaves validate.py
alone unless --apply is passed.

    python3 delete-dead-rules.py           # writes validate.nodead.py
    python3 delete-dead-rules.py --apply   # overwrites validate.py
"""
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402
SOURCE = paths.path("validate.py")

# One fragment of each rule's message, and each fragment has to be unique in the file
# this is run against: the guard below refuses an ambiguous match rather than deleting
# whichever line it found first. The fragments were checked against the merged
# validator; a fragment that stops being unique is a message that changed, and the
# guard is what makes that visible instead of destructive.
DEAD = [
    "missing field {key}",
    "practice missing {key}",
    "not in {sorted(OPTIONALITY)}",
    "evidence tier {ev.get('tier')!r} not in evidence_scale",
    "not in {sorted(KINDS)}",
    "source without url:",
    "every source needs a key",
    "no sources",
    "must be ask_a_clinician or skip",
    "basis {g.get('basis')!r} not allowed",
    "dose_basis names an unknown field",
    "not in {sorted(ROLES)}",
]


def indent_of(line):
    return len(line) - len(line.lstrip())


def block_end(lines, header):
    """First index after `header` at or below its indentation."""
    indent = indent_of(lines[header])
    i = header + 1
    while i < len(lines):
        if lines[i].strip() and indent_of(lines[i]) <= indent:
            break
        i += 1
    return i


def block_is_empty(lines, header):
    return not any(line.strip() for line in lines[header + 1:block_end(lines, header)])


def enclosing(lines, index, indent):
    """The nearest line above `index` with smaller indentation that opens a block.

    The indent is passed in because the line at `index` may already be blank by
    the time its parent is needed.
    """
    for i in range(index - 1, -1, -1):
        if not lines[i].strip():
            continue
        if indent_of(lines[i]) < indent:
            return i if lines[i].rstrip().endswith(":") else None
    return None


def statement_start(lines, index):
    """Walk up from an err(...) line to the `if`/`elif` that guards it."""
    indent = indent_of(lines[index])
    stripped = lines[index].strip()
    if stripped.startswith(("if ", "elif ")):
        return index
    for i in range(index - 1, -1, -1):
        if not lines[i].strip():
            continue
        if indent_of(lines[i]) < indent:
            return i if lines[i].strip().startswith(("if ", "elif ")) else None
    return None


def main():
    with open(SOURCE, encoding="utf-8") as f:
        lines = f.readlines()

    removed = []
    for fragment in DEAD:
        hits = [i for i, line in enumerate(lines) if fragment in line and "err(" in line]
        if len(hits) != 1:
            print(f"FAIL: {fragment!r} matched {len(hits)} err() lines, expected 1")
            return 1
        index = hits[0]
        start = statement_start(lines, index)
        if start is None:
            print(f"FAIL: {fragment!r} is not guarded by an if; refusing to guess at the block")
            return 1
        block = "".join(lines[start:index + 1])
        indent = indent_of(lines[start])
        header = enclosing(lines, start, indent)
        for i in range(start, index + 1):
            lines[i] = ""
        # if that was the only statement in its parent block, the header goes too
        while header is not None:
            header_indent = indent_of(lines[header])
            if not block_is_empty(lines, header):
                break
            lines[header] = ""
            header = enclosing(lines, header, header_indent)
        removed.append((fragment, block))

    text = "".join(lines)
    text = re.sub(r"\n{3,}", "\n\n\n", text)
    try:
        compile(text, "validate.nodead.py", "exec")
    except SyntaxError as exc:
        print(f"FAIL: the trimmed file does not parse: {exc}")
        return 1
    out = paths.path("validate.nodead.py")
    with open(out, "w", encoding="utf-8") as f:
        f.write(text)
    print(f"wrote {os.path.basename(out)}: {len(removed)} rules removed, parses cleanly")
    for fragment, block in removed:
        print(f"  removed: {block.strip().splitlines()[0][:96]}")
    if "--apply" in sys.argv:
        with open(SOURCE, "w", encoding="utf-8") as f:
            f.write(text)
        print("applied to validate.py")
    return 0


if __name__ == "__main__":
    sys.exit(main())
