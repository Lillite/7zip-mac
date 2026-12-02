"""Generate Resources/<lang>.lproj/Localizable.strings from scripts/strings.tsv."""
import csv, os, re, sys

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
rows = list(csv.reader(open(os.path.join(root, "scripts/strings.tsv"), encoding="utf-8"), delimiter="\t", quoting=csv.QUOTE_NONE))
header, data = rows[0], rows[1:]
langs = header[1:]
ok = True
for r in data:
    if len(r) != len(header):
        print(f"bad column count for {r[0]}: {len(r)}"); ok = False; continue
    spec = sorted(re.findall(r"%[@d]", r[1]))
    for l, v in zip(langs, r[1:]):
        if sorted(re.findall(r"%[@d]", v)) != spec:
            print(f"format mismatch {r[0]} [{l}]"); ok = False
if not ok: sys.exit(1)
esc = lambda s: s.replace("\\", "\\\\").replace('"', '\\"')
for i, l in enumerate(langs, 1):
    d = os.path.join(root, "Resources", f"{l}.lproj"); os.makedirs(d, exist_ok=True)
    with open(os.path.join(d, "Localizable.strings"), "w", encoding="utf-8") as f:
        for r in data:
            f.write(f'"{r[0]}" = "{esc(r[i])}";\n')
print(f"{len(data)} keys x {len(langs)} languages")
