"""The graded numbers in a library, counted one way.

validate.py checks dose_summary against the data and build.py writes it. Both read the
numbers through this module. A second copy of the enumeration is how a summary and the
check on it come to disagree, and the summary is only as right as the count behind it.
"""


def dose_entries(practice):
    """Every graded number in a practice, in one place.

    Two shapes hold a grade: the field-keyed map under practice.dose_basis, and a
    condition row under practice.duration_by_condition that carries its own
    dose_basis. A condition row whose duration_min is [0, 0] says "no change for
    this condition" and is not a number, which is the same exclusion the library's
    own count makes.
    """
    for field, grade in (practice.get("dose_basis") or {}).items():
        # A [0, 0] duration is not a duration, so a grade filed under it is not a
        # number. This is a guard on the count rather than a rule with its own case:
        # a duration_min grade on a [0, 0] pair already fails the per-protocol rule
        # "grades duration_min but carries no duration", which runs first.
        if field == "duration_min" and practice.get("duration_min") == [0, 0]:
            continue
        yield field, grade
    for row in practice.get("duration_by_condition") or []:
        grade = row.get("dose_basis")
        if not grade:
            continue
        yield f"duration_by_condition[{row.get('condition', '?')}]", grade



def summarise(lib):
    """The dose_summary block for a library: counts, verification, groups, and the sentence."""
    by_basis, by_verified, groups = {}, {}, {}
    for protocol in lib.get("protocols", []):
        pid = protocol.get("id")
        for field, grade in dose_entries(protocol.get("practice") or {}):
            if not isinstance(grade, dict):
                continue
            basis = grade.get("basis")
            by_basis[basis] = by_basis.get(basis, 0) + 1
            if grade.get("verified"):
                by_verified[grade["verified"]] = by_verified.get(grade["verified"], 0) + 1
            groups.setdefault(basis, []).append({"protocol_id": pid, "field": field})

    total = sum(by_basis.values())
    study = by_basis.get("tested", 0) + by_basis.get("within_tested_range", 0)
    his = by_basis.get("his_heuristic", 0)
    ours = by_basis.get("app_default", 0)
    pooled = by_basis.get("pooled_range", 0)
    methods = by_verified.get("methods_read", 0)
    abstract = by_verified.get("abstract_read", 0)

    # The shape the validator reads: a count, then its own words, in the same clause. Each
    # clause is emitted only when its count is not zero, and a verification level rides in
    # the clause of the number it verified.
    clauses = [f"Of {total} numbers, {his} {'is' if his == 1 else 'are'} Huberman's judgement"]
    if study:
        clause = f"{study} {'rests' if study == 1 else 'rest'} on a study"
        if methods:
            clause += f" ({methods} at methods level)"
            methods = 0
        elif abstract:
            clause += f" ({abstract} at abstract level)"
            abstract = 0
        clauses.append(clause)
    if pooled:
        clause = f"{pooled} {'is a' if pooled == 1 else 'are a'} pooled range nothing tested against another"
        if abstract:
            clause += f" ({abstract} at abstract level)"
            abstract = 0
        clauses.append(clause)
    if ours:
        clauses.append(f"{ours} {'is ours' if ours == 1 else 'are ours'}")
    # A verification level with no study-backed number to ride in would otherwise vanish from
    # the sentence while staying in by_verified, and the validator would then refuse the words.
    if methods:
        clauses.append(f"{methods} read at methods level")
    if abstract:
        clauses.append(f"{abstract} read at abstract level")
    sentence = clauses[0] if len(clauses) == 1 else ", ".join(clauses[:-1]) + ", and " + clauses[-1]

    return {
        "graded": total,
        "by_basis": by_basis,
        "by_verified": by_verified,
        "sentence": sentence + ".",
        "groups": groups,
    }
