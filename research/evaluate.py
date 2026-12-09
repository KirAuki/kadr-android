"""Offline MovieLens reference. Run from the repository root with Python 3."""
import argparse
import csv
import hashlib
import json
import math
from collections import defaultdict
from pathlib import Path
from statistics import mean

LOCAL = Path("research/local")
SIMILAR = Path("app/src/main/assets/film-similar.json")
RANKING_VERSION = "kadr-rank-3"
# Mirrors GENRE_WEIGHT, NEIGHBOR_WEIGHT and CONTENT_WEIGHT in Ranking.kt.
WEIGHTS = {"genre": 0.5, "neighbors": 0.5, "content": 0.1}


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
    def __init__(self, data, similar=None):
        self.genres = {i: g.split(" · ") for i, _, _, g, _ in data["movies"]}
        self.pop = {r[0]: r[4] for r in data["movies"]}
        self.order = sorted(self.pop, key=lambda i: (-self.pop[i], i))
        self.by_genre = defaultdict(list)
        for i in self.order:
            for g in self.genres[i]:
                self.by_genre[g].append(i)
        self.neighbors = {i: row for i, row in data["neighbors"] if row}
        self.similar = load_similar(set(self.pop)) if similar is None else similar

    def rank(self, history, budget, method="hybrid", count=10):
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
            for g in sorted(weights, key=lambda x: (-weights[x], x)):
                if weights[g] > 0:
                    yield from self.by_genre[g]
            yield from self.order

        candidates = {}
        for i in sources():
            if len(candidates) == cap:
                break
            if i not in seen and i not in candidates:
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

        scored = [(i, score(i)) for i in candidates]
        scored.sort(key=lambda entry: (-entry[1], -self.pop[entry[0]], entry[0]))
        return scored[:count], len(candidates)


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--split",choices=["validation","test"],default="validation")
    args=parser.parse_args()
    envelope=json.loads((LOCAL/"ml-1m.kadr.json").read_text(encoding="utf-8"))
    assert hashlib.sha256(envelope["payload"].encode()).hexdigest()==envelope["sha256"]
    ref=Reference(json.loads(envelope["payload"]))
    users=[u for u in json.loads((LOCAL/"evaluation.json").read_text()) if u["split"]==args.split and u["relevant"]]
    modes = {method: ("all", method) for method in ("popularity", "genre", "knn", "content")}
    modes["reference"] = ("all", "hybrid")
    modes.update({budget: (budget, "hybrid") for budget in ("economy", "fixed", "full", "adaptive")})
    metrics=defaultdict(list)
    checks=[]
    with (LOCAL/(args.split+"-runs.csv")).open("w",newline="",encoding="utf-8") as file:
        writer=csv.writer(file)
        writer.writerow(["profile","mode","history","candidates","recall10","ndcg10","top_ids","rank_version"])
        for u in users:
            # Short histories exercise both branches of the adaptive budget.
            for history in (u["history"][-3:],u["history"]):
                if len(history)==3 and len(u["history"])==3 and history is u["history"]:
                    continue
                relevant=set(u["relevant"])
                for mode, (budget, method) in modes.items():
                    scored, c = ref.rank(history, budget, method)
                    top = [i for i, _ in scored]
                    hits=[1/math.log2(k+2) for k,i in enumerate(top) if i in relevant]
                    recall=len(hits)/len(relevant)
                    ndcg=sum(hits)/sum(1/math.log2(k+2) for k in range(min(len(relevant),10)))
                    metrics[mode].append((recall,ndcg,c))
                    writer.writerow([u["user"],mode,len(history),c,recall,ndcg,"|".join(map(str,top)),RANKING_VERSION])
                if args.split == "validation" and len(checks) < 12:
                    runs = []
                    for enum_budget, budget in (("Auto", "adaptive"), ("Economy", "economy"), ("Full", "full")):
                        for enum_method, method in (("Hybrid", "hybrid"), ("Genre", "genre"), ("Neighbors", "knn"),
                                                    ("Content", "content"), ("Popularity", "popularity")):
                            scored, count = ref.rank(history, budget, method)
                            runs.append({"mode": enum_budget, "method": enum_method, "top": scored, "candidates": count})
                    checks.append({"rank_version": RANKING_VERSION, "history": history, "runs": runs})
    summary={m:dict(recall10=mean(x[0] for x in v),ndcg10=mean(x[1] for x in v),candidates=mean(x[2] for x in v)) for m,v in metrics.items()}
    (LOCAL/(args.split+"-summary.json")).write_text(json.dumps({"dataset":envelope["sha256"],"rank_version":RANKING_VERSION,
        "content_edges":json.loads(SIMILAR.read_text(encoding="utf-8"))["version"] if SIMILAR.exists() else None,"profiles":len(users),"metrics":summary},indent=2))
    if args.split=="validation":
        (LOCAL/"parity.json").write_text(json.dumps(checks))
    print(args.split,len(users),json.dumps(summary))


if __name__=="__main__":
    main()
