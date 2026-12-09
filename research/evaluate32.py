"""kadr-rank-3 on MovieLens 32M catalogues of different size. Run from the repository root after prepare32.mjs:

    py -3 research/evaluate32.py [--users 2000] [--split validation]

The ranking is evaluate.Reference unchanged. A simulated user can rate only films of the catalogue, so the history is
the held-out prefix restricted to the catalogue; scenarios are its last three ratings and the whole of it. Relevant
films are all held-out ratings ≥ 4, including films missing from a small catalogue: a film the app does not have is
a miss. Metrics against relevant films inside the catalogue are reported separately.
"""
import argparse
import csv
import hashlib
import json
import math
import os
import sys
import time
from collections import defaultdict
from multiprocessing import Pool
from pathlib import Path
from statistics import mean, median, stdev

sys.path.insert(0, str(Path(__file__).resolve().parent))
from evaluate import RANKING_VERSION, Reference, load_similar  # noqa: E402

STAND = Path("research/local/ml32m-stand")
MODES = {"popularity": ("all", "popularity"), "knn": ("all", "knn"), "reference": ("all", "hybrid"),
         "economy": ("economy", "hybrid"), "fixed": ("fixed", "hybrid"), "full": ("full", "hybrid"),
         "adaptive": ("adaptive", "hybrid")}
TAIL = 100  # films with fewer training ratings exist only in the larger catalogues

_ref = None
_votes = None


def load(path):
    envelope = json.loads(path.read_text(encoding="utf-8"))
    assert hashlib.sha256(envelope["payload"].encode()).hexdigest() == envelope["sha256"], path
    return envelope["sha256"], json.loads(envelope["payload"])


def init(path, votes_path):
    global _ref, _votes
    _, data = load(Path(path))
    known = {m[0] for m in data["movies"]}
    _ref = Reference(data, load_similar(known))
    _votes = {int(k): v[0] for k, v in json.loads(Path(votes_path).read_text()).items()}


def ndcg(top, relevant):
    hits = [1 / math.log2(k + 2) for k, i in enumerate(top) if i in relevant]
    if not relevant:
        return None, None
    ideal = sum(1 / math.log2(k + 2) for k in range(min(len(relevant), 10)))
    return len(hits) / len(relevant), sum(hits) / ideal


def run(user):
    ref = _ref
    history = [(i, r) for i, r in user["history"] if i in ref.pop]
    relevant = set(user["relevant"])
    inside = {i for i in relevant if i in ref.pop}
    rows = []
    scenarios = [("short", history[-3:]), ("full", history)] if len(history) > 3 else [("full", history)]
    for scenario, hist in scenarios:
        for mode, (budget, method) in MODES.items():
            t = time.perf_counter_ns()
            scored, candidates = ref.rank(hist, budget, method)
            elapsed = time.perf_counter_ns() - t
            top = [i for i, _ in scored]
            recall, value = ndcg(top, relevant)
            recall_in, value_in = ndcg(top, inside)
            rows.append(dict(user=user["user"], scenario=scenario, mode=mode, history=len(hist), candidates=candidates,
                             recall10=recall, ndcg10=value, recall10_in=recall_in, ndcg10_in=value_in,
                             ceiling=len(inside) / len(relevant), tail=sum(_votes.get(i, 0) < TAIL for i in top),
                             logvotes=mean(math.log(_votes.get(i, 0) + 1) for i in top) if top else 0.0,
                             ms=elapsed / 1e6, top="|".join(map(str, top))))
    return rows


def summarize(rows, size):
    by_mode = defaultdict(list)
    for r in rows:
        by_mode[r["mode"]].append(r)
    out = {}
    for mode, rs in by_mode.items():
        nd = [r["ndcg10"] for r in rs]
        inside = [r["ndcg10_in"] for r in rs if r["ndcg10_in"] is not None]
        out[mode] = dict(
            runs=len(rs), ndcg10=mean(nd), ndcg10_se=stdev(nd) / math.sqrt(len(nd)), recall10=mean(r["recall10"] for r in rs),
            ndcg10_in=mean(inside) if inside else None, candidates=mean(r["candidates"] for r in rs),
            tail_share=sum(r["tail"] for r in rs) / (10 * len(rs)), logvotes=mean(r["logvotes"] for r in rs),
            coverage=len({i for r in rs for i in r["top"].split("|") if i}) / size,
            python_ms_median=median(r["ms"] for r in rs), python_ms_p95=sorted(r["ms"] for r in rs)[int(0.95 * (len(rs) - 1))],
            short=mean(r["ndcg10"] for r in rs if r["scenario"] == "short"),
            full=mean(r["ndcg10"] for r in rs if r["scenario"] == "full"))
    return out


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--split", choices=["validation", "test"], default="validation")
    parser.add_argument("--users", type=int, default=2000, help="deterministic sample of held-out users; 0 = all")
    parser.add_argument("--catalogs", default="500,100,20,10,1")
    parser.add_argument("--workers", type=int, default=max(1, (os.cpu_count() or 2) - 1))
    args = parser.parse_args()
    prepared = json.loads((STAND / "summary.json").read_text())
    users = [u for u in json.loads((STAND / "evaluation.json").read_text()) if u["split"] == args.split and u["relevant"]]
    users.sort(key=lambda u: hashlib.sha256(f"kadr-sample/{u['user']}".encode()).hexdigest())
    if args.users:
        users = users[:args.users]
    result = {"rank_version": RANKING_VERSION, "split": args.split, "profiles": len(users), "source": prepared["sourceHash"],
              "catalogs": []}
    with (STAND / f"{args.split}-runs.csv").open("w", newline="", encoding="utf-8") as file:
        writer = None
        for threshold in map(int, args.catalogs.split(",")):
            info = next(c for c in prepared["catalogs"] if c["minRatings"] == threshold)
            started = time.perf_counter()
            with Pool(args.workers, initializer=init, initargs=(str(STAND / info["file"]), str(STAND / "votes.json"))) as pool:
                rows = [r for chunk in pool.imap(run, users, chunksize=8) for r in chunk]
            for r in rows:
                r["min_ratings"] = threshold
                r["rank_version"] = RANKING_VERSION
            if writer is None:
                writer = csv.DictWriter(file, fieldnames=list(rows[0]))
                writer.writeheader()
            writer.writerows(rows)
            entry = dict(info, metrics=summarize(rows, info["movies"]), seconds=round(time.perf_counter() - started, 1))
            result["catalogs"].append(entry)
            m = entry["metrics"]
            print(f">={threshold:<4} {info['movies']:>6} films  " + "  ".join(
                f"{k} {v['ndcg10']:.4f}" for k, v in m.items()) + f"  ({entry['seconds']} s)", flush=True)
    (STAND / f"{args.split}-summary.json").write_text(json.dumps(result, indent=2, ensure_ascii=False), encoding="utf-8")


if __name__ == "__main__":
    main()
