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


class Reference:
    def __init__(self, data):
        self.genres = {i: g.split(" · ") for i, _, _, g, _ in data["movies"]}
        self.pop = {r[0]: r[4] for r in data["movies"]}
        self.order = sorted(self.pop, key=lambda i: (-self.pop[i], i))
        self.by_genre = defaultdict(list)
        for i in self.order:
            for g in self.genres[i]:
                self.by_genre[g].append(i)
        self.neighbors = dict(data["neighbors"])

    def rank(self, history, mode):
        hist = sorted(history)
        cap, depth = {"economy": (100,10), "fixed": (300,20), "full": (1000,32),
                      "adaptive": (100,10) if len(hist)<5 else (300,20)}.get(mode,(len(self.pop),32))
        seen = {i for i,_ in hist}
        candidates = {}
        weights = defaultdict(float)
        for i,r in hist:
            w = r-3
            if not w:
                continue
            for g in self.genres[i]:
                weights[g] += w/math.sqrt(len(self.genres[i]))
            if w>0:
                for j,_ in self.neighbors.get(i,[])[:depth]:
                    if len(candidates)>=cap:
                        break
                    if j not in seen:
                        candidates[j]=None
        for g in sorted(weights,key=lambda x:(-weights[x],x)):
            if weights[g]<=0:
                break
            for i in self.by_genre[g]:
                if len(candidates)>=cap:
                    break
                if i not in seen:
                    candidates[i]=None
        for i in self.order:
            if len(candidates)>=cap:
                break
            if i not in seen:
                candidates[i]=None
        numerator, denominator = defaultdict(float), defaultdict(float)
        for i,r in hist:
            if r==3:
                continue
            for j,s in self.neighbors.get(i,[])[:depth]:
                if j in candidates:
                    numerator[j]+=(r-3)*s
                    denominator[j]+=2*s
        norm=math.sqrt(sum(v*v for v in weights.values()))
        def score(i):
            gen=self.genres[i]
            content=(1+sum(weights[g] for g in gen)/(norm*math.sqrt(len(gen))))/2 if norm else None
            knn=(1+numerator[i]/denominator[i])/2 if denominator[i] else None
            if mode=="popularity":
                return self.pop[i]
            parts=[p for p in (None if mode=="knn" else content, None if mode=="genre" else knn) if p is not None]
            return sum(parts)/len(parts) if parts else self.pop[i]
        return sorted(candidates,key=lambda i:(-score(i),i))[:10],len(candidates)


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--split",choices=["validation","test"],default="validation")
    args=parser.parse_args()
    envelope=json.loads((LOCAL/"ml-1m.kadr.json").read_text(encoding="utf-8"))
    assert hashlib.sha256(envelope["payload"].encode()).hexdigest()==envelope["sha256"]
    ref=Reference(json.loads(envelope["payload"]))
    users=[u for u in json.loads((LOCAL/"evaluation.json").read_text()) if u["split"]==args.split and u["relevant"]]
    modes=("popularity","genre","knn","reference","economy","fixed","full","adaptive")
    metrics=defaultdict(list)
    checks=[]
    with (LOCAL/(args.split+"-runs.csv")).open("w",newline="",encoding="utf-8") as file:
        writer=csv.writer(file)
        writer.writerow(["profile","mode","history","candidates","recall10","ndcg10","top_ids"])
        for u in users:
            # Short histories exercise both branches of the adaptive budget.
            for history in (u["history"][-3:],u["history"]):
                if len(history)==3 and len(u["history"])==3 and history is u["history"]:
                    continue
                relevant=set(u["relevant"])
                for mode in modes:
                    top,c=ref.rank(history,mode)
                    hits=[1/math.log2(k+2) for k,i in enumerate(top) if i in relevant]
                    recall=len(hits)/len(relevant)
                    ndcg=sum(hits)/sum(1/math.log2(k+2) for k in range(min(len(relevant),10)))
                    metrics[mode].append((recall,ndcg,c))
                    writer.writerow([u["user"],mode,len(history),c,recall,ndcg,"|".join(map(str,top))])
                    if len(checks)<12 and mode=="adaptive":
                        checks.append({"history":history,"expected":top})
    summary={m:dict(recall10=mean(x[0] for x in v),ndcg10=mean(x[1] for x in v),candidates=mean(x[2] for x in v)) for m,v in metrics.items()}
    (LOCAL/(args.split+"-summary.json")).write_text(json.dumps({"dataset":envelope["sha256"],"profiles":len(users),"metrics":summary},indent=2))
    if args.split=="validation":
        (LOCAL/"parity.json").write_text(json.dumps(checks))
    print(args.split,len(users),json.dumps(summary))


if __name__=="__main__":
    main()
