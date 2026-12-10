"""Paired differences between two modes of one evaluate32.py runs file, ± standard error over the same scenarios:

    py -3 research/paired.py research/local/ml32m-stand/validation-runs-disc-app.csv slot1-hybrid:adaptive [a:b ...]

Recall of a stratum is compared only on scenarios that have relevant films of that stratum.
"""
import csv
import math
import sys
from collections import defaultdict
from statistics import mean, stdev

METRICS = ("ndcg10", "psr10", "recall_head", "recall_mid", "recall_tail")


def metric(row, name):
    if name.startswith("recall_"):
        stratum = name[7:]
        relevant = int(row[f"rel_{stratum}"])
        return int(row[f"hit_{stratum}"]) / relevant if relevant else None
    return float(row[name]) if row[name] not in ("", "None") else None


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    path, pairs = sys.argv[1], [p.split(":") for p in sys.argv[2:]]
    rows = defaultdict(dict)
    with open(path, encoding="utf-8") as file:
        for r in csv.DictReader(file):
            rows[(r["user"], r["scenario"])][r["mode"]] = r
    for a, b in pairs:
        out = []
        for name in METRICS:
            d = [metric(m[a], name) - metric(m[b], name) for m in rows.values()
                 if a in m and b in m and metric(m[a], name) is not None]
            if len(d) > 1:
                out.append(f"{name} {mean(d):+.4f} ± {stdev(d) / math.sqrt(len(d)):.4f} (n={len(d)})")
        print(f"{a} − {b}: " + "; ".join(out))


if __name__ == "__main__":
    main()
