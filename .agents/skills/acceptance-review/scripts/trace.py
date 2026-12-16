"""List direct PRD links and source lines. Never infer implementation or test status."""
import re
import sys
from pathlib import Path

prd = Path(__file__).resolve().parents[4] / "docs/requirements/PRD.md"
definitions, cases = {}, {}
for n, row in enumerate(prd.read_text(encoding="utf-8-sig").splitlines(), 1):
    match = re.match(r"^(?:\|\s*|###\s+|- \*\*)([GHBXO]\d+)(?:\s|\*)", row)
    if match:
        key = match[1]
        if key in definitions:
            sys.exit(f"Duplicate {key} at L{n}")
        definitions[key] = n
    if row.startswith("| AC"):
        key, refs, action, expected = map(str.strip, row.strip("|").split("|"))
        if not re.fullmatch(r"AC\d+", key) or key in cases:
            sys.exit(f"Invalid or duplicate case at L{n}")
        cases[key] = (n, refs.split())

core = {k for k in definitions if not k.startswith("O")}
linked = {r for _, refs in cases.values() for r in refs}
targets = set(sys.argv[1:])
unknown = (targets - cases.keys() - definitions.keys()) | (linked - definitions.keys())
if unknown or not core or not cases:
    sys.exit(f"Check PRD format or unknown IDs: {sorted(unknown)}")
print(f"PRD: {len(core)} core, {len(cases)} AC; core without AC: {sorted(core-linked)}")
for key, (n, refs) in cases.items():
    if not targets or key in targets or targets.intersection(refs):
        print(f"{key}@{n}", *(f"{r}@{definitions[r]}" for r in refs))
for key in sorted(targets - linked - cases.keys()):
    print(f"{key}@{definitions[key]}: no direct AC")
