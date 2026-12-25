#!/usr/bin/env python3
"""The modules a script imports from beside itself, derived from the imports.

A fixture copies a script into a throwaway directory and runs it there, so every module
it imports from its own directory has to travel with it. Derived rather than listed,
because a list carries the modules that existed when it was written and the next one
arrives as a broken fixture that reads as broken data.

Two shapes are read, because the validator uses both: `import schema_check` names the
module in node.names, and `from dose import dose_entries` names it in node.module. The
first version read only the second. schema_check.py was then not copied, and the
mutation suite reported 46 rejected and 26 skipped where it should have reported 69 and
3: a fixture that had lost a module presented as a suite with fewer cases, not as a
broken suite, and nothing failed. In the fuzz suite the same omission made a case that
removes schema_check.py pass for the wrong reason, because the file was not there to
begin with. Both shapes are read for that reason, and mutations.py's fixture_smoke()
is the guard against the shape nobody has thought of yet.

This derivation used to exist twice, in protocols/tests/mutations.py and
protocols/tests/fuzz.py, with identical bodies and different docstrings, while the
workflow carried a third answer to the same question in `cp protocols/*.py`. A change to
how a module travels had to be made in three places, which is the defect the derivation
was introduced to fix, one level up. It lives here now and both fixtures import it.
"""
import ast
import os


def module_files(script):
    """The modules `script` imports from beside itself, by filename, sorted.

    Only files that are actually there are returned: an import of something that is not
    a file beside the script (a standard-library module, a third-party package, a
    package directory) is not a file to copy.
    """
    tree = ast.parse(open(script, encoding="utf-8").read())
    beside = os.path.dirname(script)
    names = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            modules = [alias.name.split(".")[0] for alias in node.names]
        elif isinstance(node, ast.ImportFrom) and not node.level and node.module:
            modules = [node.module.split(".")[0]]
        else:
            continue
        for module in modules:
            if os.path.exists(os.path.join(beside, module + ".py")):
                names.add(module + ".py")
    return sorted(names)
