"""The app's ranking (evaluate.Reference) on MovieLens 32M catalogues of different size. Run from the repository root
after prepare32.mjs:

    py -3 research/evaluate32.py [--users 2000] [--split validation] [--catalogs 500,100] [--content-weight 0.1]
                                 [--modes adaptive,shelf-hybrid,slot1-hybrid]

A simulated user can rate only films of the catalogue, so the history is the held-out prefix restricted to the
catalogue; scenarios are its last three ratings and the whole of it. Relevant films are all held-out ratings ≥ 4,
including films missing from a small catalogue: a film the app does not have is a miss. Metrics against relevant films
inside the catalogue are reported separately.

Long-tail metrics. Held-out positives are dominated by popular films, so NDCG barely notices what happens to the rest.
Films are split by training ratings into a head (the most rated films that together hold 80 % of training ratings,
Abdollahpouri et al. 2019), a middle (from 100 ratings, the smallest film of the shipped catalogue, up to the head)
and a tail (fewer than 100). Reported per mode:
  recall10_<stratum>  share of relevant films of the stratum found in the top 10, averaged over runs that have any;
  psr10               popularity-stratified recall (Steck 2011): hits and relevant films weighted by 1/sqrt(likes + 1);
  nonhead_share       share of top-10 slots outside the head;
  novelty             mean self-information −log2(ratings / training users) of the top 10, in bits.

Discoveries (Reference.rank(discovery=True)): candidates only outside the head of the catalogue, reached by edges of
liked films and recommended by them. shelf-<method> is such a list on its own (a separate shelf), slot<k>-<method>
gives the last k places of the adaptive hybrid top 10 to it (evaluate.blend).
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
import evaluate  # noqa: E402
from evaluate import RANKING_VERSION, Reference, blend, head_threshold, load_similar  # noqa: E402

STAND = Path("research/local/ml32m-stand")
MODES = {"popularity": ("all", "popularity"), "knn": ("all", "knn"), "content": ("all", "content"),
         "reference": ("all", "hybrid"), "economy": ("economy", "hybrid"), "fixed": ("fixed", "hybrid"),
         "full": ("full", "hybrid"), "adaptive": ("adaptive", "hybrid")}
DISCOVERY = {f"shelf-{m}": (0, m) for m in ("content", "hybrid")}
DISCOVERY.update({f"slot{k}-{m}": (k, m) for k in (1, 2, 3) for m in ("content", "hybrid")})
# 20-film views: compare their recall and PSR, not NDCG or the non-head share (both assume 10 places).
CONTROL = {"page2": "places 11-20 of the adaptive hybrid: what ten more regular places would show instead of a shelf",
           "top20": "the adaptive hybrid top 20",
           "main+shelf": "the adaptive hybrid top 10, then up to 10 discoveries (hybrid) not already among them"}
STRATA = ("head", "mid", "tail")
TAIL = 100  # the smallest film of the shipped catalogue has this many training ratings
PSR_POWER = 0.5

_ref = None
_votes = None   # film -> training ratings
_weight = None  # film -> 1 / (likes + 1) ** PSR_POWER
_head = None    # training ratings of the least rated head film
_users = None   # training users, for novelty
_modes = None   # names of MODES and DISCOVERY to run


def load(path):
    envelope = json.loads(path.read_text(encoding="utf-8"))
    assert hashlib.sha256(envelope["payload"].encode()).hexdigest() == envelope["sha256"], path
    return envelope["sha256"], json.loads(envelope["payload"])


def stratum(film):
    votes = _votes.get(film, 0)
    return "head" if votes >= _head else "mid" if votes >= TAIL else "tail"


def init(path, votes_path, content_weight, train_users, similar_path, modes):
    global _ref, _votes, _weight, _head, _users, _modes
    evaluate.WEIGHTS["content"] = content_weight
    evaluate.SIMILAR = Path(similar_path)
    _modes = modes
    raw = {int(k): v for k, v in json.loads(Path(votes_path).read_text()).items()}
    _votes = {i: v[0] for i, v in raw.items()}
    _, data = load(Path(path))
    known = {m[0] for m in data["movies"]}
    _ref = Reference(data, load_similar(known), _votes)
    _weight = {i: 1 / (v[1] + 1) ** PSR_POWER for i, v in raw.items()}
    _head = head_threshold(_votes)
    _users = train_users


def ndcg(top, relevant):
    hits = [1 / math.log2(k + 2) for k, i in enumerate(top) if i in relevant]
    if not relevant:
        return None, None
    ideal = sum(1 / math.log2(k + 2) for k in range(min(len(relevant), 10)))
    return len(hits) / len(relevant), sum(hits) / ideal


def tail_metrics(top, relevant):
    """Per-stratum relevant and hit counts, popularity-stratified recall and the popularity profile of the top 10."""
    out = {}
    for name in STRATA:
        group = [i for i in relevant if stratum(i) == name]
        out[f"rel_{name}"] = len(group)
        out[f"hit_{name}"] = sum(i in top for i in group)
    weight = lambda i: _weight.get(i, 1.0)
    out["psr10"] = sum(weight(i) for i in top if i in relevant) / sum(weight(i) for i in relevant)
    out["nonhead"] = sum(stratum(i) != "head" for i in top)
    out["novelty"] = mean(-math.log2(max(_votes.get(i, 0), 1) / _users) for i in top) if top else 0.0
    return out


def run(user):
    ref = _ref
    history = [(i, r) for i, r in user["history"] if i in ref.pop]
    relevant = set(user["relevant"])
    inside = {i for i in relevant if i in ref.pop}
    rows = []
    scenarios = [("short", history[-3:]), ("full", history)] if len(history) > 3 else [("full", history)]
    for scenario, hist in scenarios:
        for mode in _modes:
            t = time.perf_counter_ns()
            name, _, deep = mode.partition("@")  # "@full": discoveries scan edges with that budget
            deep = deep or "adaptive"
            if mode in MODES:
                scored, candidates = ref.rank(hist, *MODES[mode])
            elif mode in ("page2", "top20"):
                scored, candidates = ref.rank(hist, "adaptive", "hybrid", count=20)
                scored = scored[10:] if mode == "page2" else scored
            elif name == "main+shelf":
                scored, candidates = ref.rank(hist, "adaptive", "hybrid")
                shown = {i for i, _ in scored}
                found, _ = ref.rank(hist, deep, "hybrid", count=20, discovery=True)
                scored += [entry for entry in found if entry[0] not in shown][:10]
            else:
                slots, method = DISCOVERY[name]
                found, candidates = ref.rank(hist, deep, method, discovery=True)
                if slots:
                    main, pool = ref.rank(hist, "adaptive", "hybrid")
                    scored, candidates = blend(main, found, 10, slots), max(pool, candidates)
                else:
                    scored = found
            elapsed = time.perf_counter_ns() - t
            top = [i for i, _ in scored]
            recall, value = ndcg(top, relevant)
            recall_in, value_in = ndcg(top, inside)
            rows.append(dict(user=user["user"], scenario=scenario, mode=mode, history=len(hist), candidates=candidates,
                             recall10=recall, ndcg10=value, recall10_in=recall_in, ndcg10_in=value_in,
                             ceiling=len(inside) / len(relevant), **tail_metrics(top, relevant),
                             logvotes=mean(math.log(_votes.get(i, 0) + 1) for i in top) if top else 0.0,
                             ms=elapsed / 1e6, top="|".join(map(str, top))))
    return rows


def mean_se(values):
    values = list(values)
    if not values:
        return None, None
    return mean(values), (stdev(values) / math.sqrt(len(values)) if len(values) > 1 else 0.0)


def summarize(rows, size):
    by_mode = defaultdict(list)
    for r in rows:
        by_mode[r["mode"]].append(r)
    out = {}
    for mode, rs in by_mode.items():
        nd = [r["ndcg10"] for r in rs]
        inside = [r["ndcg10_in"] for r in rs if r["ndcg10_in"] is not None]
        entry = dict(
            runs=len(rs), ndcg10=mean(nd), ndcg10_se=stdev(nd) / math.sqrt(len(nd)), recall10=mean(r["recall10"] for r in rs),
            ndcg10_in=mean(inside) if inside else None, candidates=mean(r["candidates"] for r in rs),
            nonhead_share=sum(r["nonhead"] for r in rs) / (10 * len(rs)), novelty=mean(r["novelty"] for r in rs),
            logvotes=mean(r["logvotes"] for r in rs),
            coverage=len({i for r in rs for i in r["top"].split("|") if i}) / size,
            python_ms_median=median(r["ms"] for r in rs), python_ms_p95=sorted(r["ms"] for r in rs)[int(0.95 * (len(rs) - 1))],
            short=mean(r["ndcg10"] for r in rs if r["scenario"] == "short"),
            full=mean(r["ndcg10"] for r in rs if r["scenario"] == "full"))
        entry["psr10"], entry["psr10_se"] = mean_se(r["psr10"] for r in rs)
        for name in STRATA:
            having = [r for r in rs if r[f"rel_{name}"]]
            entry[f"recall10_{name}"], entry[f"recall10_{name}_se"] = mean_se(r[f"hit_{name}"] / r[f"rel_{name}"] for r in having)
            entry[f"runs_{name}"] = len(having)
        out[mode] = entry
    return out


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--split", choices=["validation", "test"], default="validation")
    parser.add_argument("--users", type=int, default=2000, help="deterministic sample of held-out users; 0 = all")
    parser.add_argument("--catalogs", default="500,100,20,10,1")
    parser.add_argument("--content-weight", type=float, default=evaluate.WEIGHTS["content"],
                        help="weight of plot/people neighbours in the hybrid (the app uses evaluate.WEIGHTS)")
    parser.add_argument("--similar", default=str(evaluate.SIMILAR),
                        help="content edges; research/local/stand-content/film-similar.json also covers films with 10-99 ratings")
    parser.add_argument("--tag", default="", help="suffix of the output files, e.g. -content025")
    parser.add_argument("--modes", default=",".join(MODES), help=f"subset of {', '.join([*MODES, *DISCOVERY, *CONTROL])}; '@full' etc. after a discovery mode sets its budget")
    parser.add_argument("--workers", type=int, default=max(1, (os.cpu_count() or 2) - 1))
    args = parser.parse_args()
    modes = args.modes.split(",")
    unknown = [m for m in modes if m not in MODES and m.partition("@")[0] not in DISCOVERY and m.partition("@")[0] not in CONTROL]
    if unknown:
        parser.error(f"unknown modes: {unknown}")
    prepared = json.loads((STAND / "summary.json").read_text())
    users = [u for u in json.loads((STAND / "evaluation.json").read_text()) if u["split"] == args.split and u["relevant"]]
    users.sort(key=lambda u: hashlib.sha256(f"kadr-sample/{u['user']}".encode()).hexdigest())
    if args.users:
        users = users[:args.users]
    votes = {int(k): v[0] for k, v in json.loads((STAND / "votes.json").read_text()).items()}
    evaluate.SIMILAR = Path(args.similar)
    similar = json.loads(evaluate.SIMILAR.read_text(encoding="utf-8")) if evaluate.SIMILAR.exists() else {}
    result = {"rank_version": RANKING_VERSION, "split": args.split, "profiles": len(users), "source": prepared["sourceHash"],
              "content_version": similar.get("version"), "content_weight": args.content_weight,
              "head_min_ratings": head_threshold(votes), "tail_below": TAIL, "catalogs": []}
    with (STAND / f"{args.split}-runs{args.tag}.csv").open("w", newline="", encoding="utf-8") as file:
        writer = None
        for threshold in map(int, args.catalogs.split(",")):
            info = next(c for c in prepared["catalogs"] if c["minRatings"] == threshold)
            started = time.perf_counter()
            initargs = (str(STAND / info["file"]), str(STAND / "votes.json"), args.content_weight, prepared["trainUsers"],
                        args.similar, modes)
            with Pool(args.workers, initializer=init, initargs=initargs) as pool:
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
            print(f">={threshold:<4} {info['movies']:>6} films ({entry['seconds']} s)", flush=True)
            for mode, m in entry["metrics"].items():
                print(f"   {mode:<10} ndcg {m['ndcg10']:.4f}  psr {m['psr10']:.4f}  recall head {m['recall10_head']:.4f}"
                      f"  mid {m['recall10_mid'] or 0:.4f}  tail {m['recall10_tail'] or 0:.4f}"
                      f"  non-head {m['nonhead_share']:.3f}  novelty {m['novelty']:.2f}", flush=True)
    (STAND / f"{args.split}-summary{args.tag}.json").write_text(json.dumps(result, indent=2, ensure_ascii=False), encoding="utf-8")


if __name__ == "__main__":
    main()
