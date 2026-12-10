"""Offline MovieLens reference. Run from the repository root with Python 3."""
import argparse
import csv
import hashlib
import json
import math
import os
from collections import defaultdict
from multiprocessing import Pool
from pathlib import Path
from statistics import mean

LOCAL = Path("research/local")
SIMILAR = Path("app/src/main/assets/film-similar.json")
RANKING_VERSION = "kadr-rank-4"
# Mirrors GENRE_WEIGHT, NEIGHBOR_WEIGHT and CONTENT_WEIGHT in Ranking.kt.
WEIGHTS = {"genre": 0.5, "neighbors": 0.5, "content": 0.1}
# Mirrors HEAD_SHARE and PAGE_SIZE in Ranking.kt.
HEAD_SHARE = 0.8
PAGE = 10


def head_threshold(votes):
    """Ratings of the least rated film among the most rated ones that together hold HEAD_SHARE of all ratings
    (Abdollahpouri et al. 2019). 0 when there are no ratings."""
    counts = sorted(votes.values(), reverse=True)
    target, total = HEAD_SHARE * sum(counts), 0
    for count in counts:
        total += count
        if total >= target:
            return count
    return 0


def blend(main, extra, count, slots):
    """The last [slots] places of every page of PAGE go to [extra] (discoveries) while it lasts, the rest to [main];
    a film appears once. A longer count is a longer prefix of the same order."""
    out, used, mi, ei = [], set(), 0, 0
    while len(out) < count:
        pick = None
        if len(out) % PAGE >= PAGE - slots:
            while ei < len(extra) and extra[ei][0] in used:
                ei += 1
            if ei < len(extra):
                pick = extra[ei]
        if pick is None:
            while mi < len(main) and main[mi][0] in used:
                mi += 1
            if mi == len(main):
                while ei < len(extra) and extra[ei][0] in used:
                    ei += 1
                if ei == len(extra):
                    break
                pick = extra[ei]
            else:
                pick = main[mi]
        out.append(pick)
        used.add(pick[0])
    return out


def load_similar(known):
    """Content edges in the order the app keeps them: targets outside the catalogue and self-loops are dropped."""
    if not SIMILAR.exists():
        return {}
    edges = json.loads(SIMILAR.read_text(encoding="utf-8"))["edges"]
    out = {}
    for key, row in edges.items():
        source = int(key)
        if source in known:
            out[source] = [(t, s) for t, s in row if t in known and t != source]
    return out


class Reference:
    def __init__(self, data, similar=None, votes=None):
        # A film without genres (ML-32M "(no genres listed)", stored as "") stays in the catalogue but is never a candidate.
        self.genres = {i: g.split(" · ") if g else [] for i, _, _, g, _ in data["movies"]}
        self.pop = {r[0]: r[4] for r in data["movies"]}
        self.order = sorted(self.pop, key=lambda i: (-self.pop[i], i))
        self.by_genre = defaultdict(list)
        for i in self.order:
            for g in self.genres[i]:
                self.by_genre[g].append(i)
        self.neighbors = {i: row for i, row in data["neighbors"] if row}
        self.similar = load_similar(set(self.pop)) if similar is None else similar
        # Head of the catalogue by training ratings; discoveries are drawn from the other films.
        catalogue = {i: votes.get(i, 0) for i in self.pop} if votes else {}
        threshold = head_threshold(catalogue)
        self.head = {i for i, v in catalogue.items() if threshold and v >= threshold}

    def rank(self, history, budget, method="hybrid", count=10, discovery=False):
        """[discovery]: only films outside the head reached by edges of the history, and only those the edges
        recommend (positive co-rating or content evidence)."""
        hist = sorted((i, r) for i, r in history if i in self.pop)
        cap, depth = {"economy": (100, 10), "fixed": (300, 20), "full": (1000, 32),
                      "adaptive": (100, 10) if len(hist) < 5 else (300, 20),
                      "all": (len(self.pop), 32)}[budget]
        seen = {i for i, _ in hist}
        weights = defaultdict(float)
        use_genre = method in ("hybrid", "genre")
        use_neighbors = bool(self.neighbors) and method in ("hybrid", "knn")
        use_content = bool(self.similar) and method in ("hybrid", "content")
        if use_genre:
            for i, r in hist:
                if r != 3:
                    for g in self.genres[i]:
                        weights[g] += (r - 3) / math.sqrt(len(self.genres[i]))

        def sources():
            liked = sorted(((i, r) for i, r in hist if r > 3), key=lambda x: (-x[1], x[0]))
            rows = []
            if use_neighbors:
                rows += [self.neighbors[i] for i, _ in liked if i in self.neighbors]
            if use_content:
                rows += [self.similar[i] for i, _ in liked if i in self.similar]
            for layer in range(depth if rows else 0):
                for row in rows:
                    if layer < len(row):
                        yield row[layer][0]
            if discovery:
                return
            for g in sorted(weights, key=lambda x: (-weights[x], x)):
                if weights[g] > 0:
                    yield from self.by_genre[g]
            yield from self.order

        candidates = {}
        for i in sources():
            if len(candidates) == cap:
                break
            if i not in seen and i not in candidates and self.genres[i] and not (discovery and i in self.head):
                candidates[i] = len(candidates)

        def accumulate(rows):
            total = defaultdict(float)
            for i, r in hist:
                if r != 3:
                    for j, similarity in rows.get(i, [])[:depth]:
                        if j in candidates:
                            total[j] += (r - 3) * similarity
            return total

        collaborative = accumulate(self.neighbors) if use_neighbors else {}
        content = accumulate(self.similar) if use_content else {}
        scale = lambda sums: max([sums.get(j, 0.0) for j in candidates] + [0.0]) or 1.0
        neighbor_scale, content_scale = scale(collaborative), scale(content)
        norm = math.sqrt(sum(w * w for w in weights.values()))
        has_genre = use_genre and norm > 0
        total_weight = (WEIGHTS["genre"] if has_genre else 0) + (WEIGHTS["neighbors"] if use_neighbors else 0) +             (WEIGHTS["content"] if use_content else 0)

        def score(i):
            if not total_weight:
                return self.pop[i]
            value = 0.0
            if has_genre:
                genres = self.genres[i]
                value += WEIGHTS["genre"] * (1 + sum(weights.get(g, 0) for g in genres) / (norm * math.sqrt(len(genres)))) / 2
            if use_neighbors:
                value += WEIGHTS["neighbors"] * collaborative.get(i, 0.0) / neighbor_scale
            if use_content:
                value += WEIGHTS["content"] * content.get(i, 0.0) / content_scale
            return value / total_weight

        def evidence(i):
            return (WEIGHTS["neighbors"] * collaborative.get(i, 0.0) / neighbor_scale if use_neighbors else 0.0) + \
                (WEIGHTS["content"] * content.get(i, 0.0) / content_scale if use_content else 0.0)

        scored = [(i, score(i)) for i in candidates if not discovery or evidence(i) > 0]
        scored.sort(key=lambda entry: (-entry[1], -self.pop[entry[0]], entry[0]))
        return scored[:count], len(candidates)


SCENARIO_MODES = {method: ("all", method) for method in ("popularity", "genre", "knn", "content")}
SCENARIO_MODES["reference"] = ("all", "hybrid")
SCENARIO_MODES.update({budget: (budget, "hybrid") for budget in ("economy", "fixed", "full", "adaptive")})
_ref = None


def _init(path):
    global _ref
    _ref = Reference(load_package(Path(path))[1])


def load_package(path):
    envelope = json.loads(path.read_text(encoding="utf-8"))
    assert hashlib.sha256(envelope["payload"].encode()).hexdigest() == envelope["sha256"], path
    return envelope["sha256"], json.loads(envelope["payload"])


def scenarios(user, known):
    """A user of the app can rate only films of its catalogue: last three ratings and the whole prefix inside it."""
    history = [(i, r) for i, r in user["history"] if i in known]
    return [history[-3:], history] if len(history) > 3 else [history]


def _evaluate(user):
    relevant = set(user["relevant"])
    rows = []
    for history in scenarios(user, _ref.pop):
        for mode, (budget, method) in SCENARIO_MODES.items():
            scored, c = _ref.rank(history, budget, method)
            top = [i for i, _ in scored]
            hits = [1 / math.log2(k + 2) for k, i in enumerate(top) if i in relevant]
            ideal = sum(1 / math.log2(k + 2) for k in range(min(len(relevant), 10)))
            rows.append((user["user"], mode, len(history), c, len(hits) / len(relevant), sum(hits) / ideal, top))
    return rows


def main():
    """Shipped catalogue (research/local/ml-32m.kadr.json from prepare32.mjs) on held-out users; writes parity.json for Kotlin."""
    parser = argparse.ArgumentParser()
    parser.add_argument("--split", choices=["validation", "test"], default="validation")
    parser.add_argument("--users", type=int, default=2000, help="deterministic sample of held-out users; 0 = all")
    parser.add_argument("--package", default=str(LOCAL / "ml-32m.kadr.json"))
    parser.add_argument("--evaluation", default=str(LOCAL / "ml32m-stand" / "evaluation.json"))
    parser.add_argument("--workers", type=int, default=4, help="processes; each holds the catalogue (~0.5 GB)")
    parser.add_argument("--stats", default=str(LOCAL / "ml-32m.stats.json"), help="training rating histograms of the package")
    args = parser.parse_args()
    digest, data = load_package(Path(args.package))
    votes = {int(k): sum(v) for k, v in json.loads(Path(args.stats).read_text())["votes"].items()}
    ref = Reference(data, votes=votes)
    users = [u for u in json.loads(Path(args.evaluation).read_text()) if u["split"] == args.split and u["relevant"]]
    users.sort(key=lambda u: hashlib.sha256(f"kadr-sample/{u['user']}".encode()).hexdigest())
    if args.users:
        users = users[:args.users]
    metrics = defaultdict(list)
    with Pool(args.workers, initializer=_init, initargs=(args.package,)) as pool,             (LOCAL / (args.split + "-runs.csv")).open("w", newline="", encoding="utf-8") as file:
        writer = csv.writer(file)
        writer.writerow(["profile", "mode", "history", "candidates", "recall10", "ndcg10", "top_ids", "rank_version"])
        for rows in pool.imap(_evaluate, users, chunksize=8):
            for user, mode, length, c, recall, ndcg, top in rows:
                metrics[mode].append((recall, ndcg, c))
                writer.writerow([user, mode, length, c, recall, ndcg, "|".join(map(str, top)), RANKING_VERSION])
    checks = []
    if args.split == "validation":
        # Half-star histories, including films without genres in the history, exercise the Kotlin port.
        for u in users:
            for history in scenarios(u, ref.pop):
                if len(checks) == 12:
                    break
                runs = []
                for enum_budget, budget in (("Auto", "adaptive"), ("Economy", "economy"), ("Full", "full")):
                    for enum_method, method in (("Hybrid", "hybrid"), ("Genre", "genre"), ("Neighbors", "knn"),
                                                ("Content", "content"), ("Popularity", "popularity")):
                        scored, count = ref.rank(history, budget, method)
                        runs.append({"mode": enum_budget, "method": enum_method, "top": scored, "candidates": count})
                    # Discoveries: films outside the head only, a longer list so a short pool shows.
                    for enum_method, method in (("Hybrid", "hybrid"), ("Neighbors", "knn"), ("Content", "content")):
                        scored, count = ref.rank(history, budget, method, count=30, discovery=True)
                        runs.append({"mode": enum_budget, "method": enum_method, "top": scored, "candidates": count,
                                     "discovery": True, "count": 30})
                checks.append({"rank_version": RANKING_VERSION, "history": history, "runs": runs})
        (LOCAL / "parity.json").write_text(json.dumps(checks))
    summary = {m: dict(recall10=mean(x[0] for x in v), ndcg10=mean(x[1] for x in v), candidates=mean(x[2] for x in v))
               for m, v in metrics.items()}
    (LOCAL / (args.split + "-summary.json")).write_text(json.dumps({
        "dataset": digest, "rank_version": RANKING_VERSION, "min_ratings": data.get("minRatings"),
        "content_edges": json.loads(SIMILAR.read_text(encoding="utf-8"))["version"] if SIMILAR.exists() else None,
        "profiles": len(users), "metrics": summary}, indent=2))
    print(args.split, len(users), json.dumps(summary))


if __name__ == "__main__":
    main()
