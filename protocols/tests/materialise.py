#!/usr/bin/env python3
"""Copy a script and the modules it imports from beside itself into a directory.

    python3 protocols/tests/materialise.py <directory> <script> [<script> ...]

The workflow used to materialise a flat copy of the protocols directory with
`cp protocols/*.py`, which is a third answer to a question the two fixtures had already
answered twice: it copies whatever happens to be in the directory rather than what the
script needs, so a module the validator never imports still travelled, and a package or
a subdirectory would not have travelled at all. It calls the one derivation instead
(protocols/fixture.py), so a change to how a module travels is made in one place.

    python3 protocols/tests/materialise.py "$work" validate.py
    python3 protocols/tests/materialise.py "$work" build.py
"""
import os
import shutil
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import paths  # noqa: E402  (beside this file; resolves the tree from here)

sys.path.insert(0, paths.ROOT)
import fixture  # noqa: E402  (the one derivation of a script's module set)


def materialise(destination, scripts):
    """Copy each script and its module set into destination, once each."""
    copied = []
    for script in scripts:
        source = paths.path(script)
        if not os.path.exists(source):
            raise SystemExit("no such file beside the validator: %s" % script)
        for name in [script] + fixture.module_files(source):
            target = os.path.join(destination, name)
            if target in copied:
                continue
            source = paths.path(name)
            if not os.path.exists(source):
                raise SystemExit("no such file beside the validator: %s" % name)
            shutil.copy(source, target)
            copied.append(target)
    return copied


def main(argv):
    if len(argv) < 3:
        print("usage: materialise.py <directory> <script> [<script> ...]", file=sys.stderr)
        return 2
    destination = argv[1]
    if not os.path.isdir(destination):
        print("not a directory: %s" % destination, file=sys.stderr)
        return 2
    copied = materialise(destination, argv[2:])
    print("copied %d file(s) into %s: %s"
          % (len(copied), destination, ", ".join(os.path.basename(p) for p in copied)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
