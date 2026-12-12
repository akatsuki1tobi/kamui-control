"""Shows how many recorded remotes the app has for each brand in remotes/wanted.txt.

Usage:  python -I tools/coverage.py
"""
import json, os, re, sys, unicodedata

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def key(b):
    b = unicodedata.normalize("NFD", b.lower())
    return re.sub(r"[^a-z0-9]", "", b)


def main():
    if hasattr(sys.stdout, "reconfigure"): sys.stdout.reconfigure(encoding="utf-8")
    with open(os.path.join(ROOT, "app/src/main/assets/kc_index.json"), encoding="utf-8") as f: index = json.load(f)
    have = {}
    for c in index["cats"]:
        for b in c["brands"]:
            k = (c["kind"], key(b["n"]))
            have[k] = have.get(k, 0) + len(b["m"])
    regions = {}
    with open(os.path.join(ROOT, "remotes/wanted.txt"), encoding="utf-8") as f:
        for line in f:
            if not line.strip() or line.startswith("#"): continue
            region, kind, brand = [x.strip() for x in line.split(";")]
            regions.setdefault(region, []).append((brand, kind, have.get((kind, key(brand)), 0)))
    total = covered = 0
    for region, rows in regions.items():
        n = sum(1 for r in rows if r[2]); total += len(rows); covered += n
        print("%s: %d of %d" % (region, n, len(rows)))
        for brand, kind, count in rows: print("    %-12s %-4s %s" % (brand, kind, count or "missing"))
    print("\nWanted brands covered: %d of %d" % (covered, total))


if __name__ == "__main__":
    main()
