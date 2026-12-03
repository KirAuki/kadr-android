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
RANKING_VERSION = "kadr-rank-2"


class Reference:
    def __init__(self, data):
        self.genres = {i: g.split(" · ") for i, _, _, g, _ in data["movies"]}
        self.pop = {r[0]: r[4] for r in data["movies"]}
        self.order = sorted(self.pop, key=lambda i: (-self.pop[i], i))
        self.by_genre = defaultdict(list)
        for i in self.order:
            for g in self.genres[i]:
                self.by_genre[g].append(i)
        self.neighbors = {i: row for i, row in data["neighbors"] if row}

    def rank(self, history, budget, method="hybrid"):
        hist = sorted((i, r) for i, r in history if i in self.pop)
        cap, depth = {"economy": (100, 10), "fixed": (300, 20), "full": (1000, 32),
                      "adaptive": (100, 10) if len(hist) < 5 else (300, 20),
                      "all": (len(self.pop), 32)}[budget]
        seen = {i for i, _ in hist}
        weights = defaultdict(float)
        use_neighbors = bool(self.neighbors) and method in ("hybrid", "knn")
        if method in ("hybrid", "genre"):
            for i, r in hist:
                if r != 3:
                    for g in self.genres[i]:
                        weights[g] += (r - 3) / math.sqrt(len(self.genres[i]))

        def sources():
            if use_neighbors:
                liked = sorted(((i, r) for i, r in hist if r > 3), key=lambda x: (-x[1], x[0]))
                rows = [self.neighbors[i][:depth] for i, _ in liked if i in self.neighbors]
                for layer in range(depth):
                    for row in rows:
                        if layer < len(row):
                            yield row[layer][0]
            for g in sorted(weights, key=lambda x: (-weights[x], x)):
                if weights[g] > 0:
                    yield from self.by_genre[g]
            yield from self.order

        candidates = set()
        for i in sources():
            if i not in seen:
                candidates.add(i)
            if len(candidates) == cap:
                break

        weighted = defaultdict(float)
        support = defaultdict(float)
        if use_neighbors:
            for i, r in hist:
                if r != 3:
                    for j, similarity in self.neighbors.get(i, [])[:depth]:
                        if j in candidates:
                            weighted[j] += (r / 5) * similarity
                            support[j] += similarity
        norm = math.sqrt(sum(w * w for w in weights.values()))

        def score(i):
            neighbor_score = (self.pop[i] + weighted[i]) / (1 + support[i])
            if not norm:
                return neighbor_score
            genres = self.genres[i]
            content = (1 + sum(weights.get(g, 0) for g in genres) / (norm * math.sqrt(len(genres)))) / 2
            return (content + neighbor_score) / 2 if use_neighbors else content

        scored = [(i, score(i)) for i in candidates]
        scored.sort(key=lambda entry: (-entry[1], -self.pop[entry[0]], entry[0]))
        return scored[:10], len(candidates)


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--split",choices=["validation","test"],default="validation")
    args=parser.parse_args()
    envelope=json.loads((LOCAL/"ml-1m.kadr.json").read_text(encoding="utf-8"))
    assert hashlib.sha256(envelope["payload"].encode()).hexdigest()==envelope["sha256"]
    ref=Reference(json.loads(envelope["payload"]))
    users=[u for u in json.loads((LOCAL/"evaluation.json").read_text()) if u["split"]==args.split and u["relevant"]]
    modes = {method: ("all", method) for method in ("popularity", "genre", "knn")}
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
                        for enum_method, method in (("Hybrid", "hybrid"), ("Genre", "genre"),
                                                    ("Neighbors", "knn"), ("Popularity", "popularity")):
                            scored, count = ref.rank(history, budget, method)
                            runs.append({"mode": enum_budget, "method": enum_method, "top": scored, "candidates": count})
                    checks.append({"rank_version": RANKING_VERSION, "history": history, "runs": runs})
    summary={m:dict(recall10=mean(x[0] for x in v),ndcg10=mean(x[1] for x in v),candidates=mean(x[2] for x in v)) for m,v in metrics.items()}
    (LOCAL/(args.split+"-summary.json")).write_text(json.dumps({"dataset":envelope["sha256"],"rank_version":RANKING_VERSION,"profiles":len(users),"metrics":summary},indent=2))
    if args.split=="validation":
        (LOCAL/"parity.json").write_text(json.dumps(checks))
    print(args.split,len(users),json.dumps(summary))


if __name__=="__main__":
    main()
