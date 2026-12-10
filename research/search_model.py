"""Search by meaning: a static query encoder distilled from rubert-tiny2, its evaluation and the app asset.

The phone has no room for the full model (83,828 × 312 token embeddings alone, plus a runtime), so queries are encoded
the Model2Vec way (Tulkens & van Dongen, 2024): every vocabulary token is passed through rubert-tiny2 on its own once,
offline, and a query becomes the weighted mean of its tokens' vectors. That needs only a WordPiece tokenizer and a table
lookup, both in plain Kotlin. Run with the translation venv after embed_plots.py:

    <venv>\\Scripts\\python.exe research/search_model.py evaluate        # writes research/local/vectors/app/search-*.json
    <venv>\\Scripts\\python.exe research/search_model.py export --dims 128 --min-count 2

Evaluation: queries are Wikidata main subjects (P921, film-facts.json "topics") that at least MIN_FILMS films with a plot
have; the relevant films are those films. Every film with a plot is ranked by the plot alone, so the topic itself is not
an input. Reported: recall@10, recall@50 and nDCG@10, averaged over topics.
"""
import argparse
import json
import math
import re
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np
import torch
from transformers import AutoModel, AutoTokenizer

from embed_plots import MODEL, ROOT, encode, read_plots

ASSETS = ROOT / "app/src/main/assets"
OUT = ROOT / "research/local/vectors/app"
MIN_FILMS = 5
SIF = 1e-3  # weight a / (a + p(token)), Arora et al. 2017
SPECIAL = ("[PAD]", "[UNK]", "[CLS]", "[SEP]", "[MASK]")


@torch.inference_mode()
def token_vectors(tokenizer, model, position, batch=2048):
    """Output for every vocabulary token alone, "[CLS] token [SEP]": position 0 is the sentence (CLS) vector the model
    was trained to produce, position 1 the token's own contextual vector."""
    size = len(tokenizer.vocab)
    out = np.zeros((size, model.config.hidden_size), dtype=np.float32)
    for start in range(0, size, batch):
        ids = torch.arange(start, min(start + batch, size)).unsqueeze(1)
        n = len(ids)
        inputs = torch.cat([torch.full((n, 1), tokenizer.cls_token_id), ids, torch.full((n, 1), tokenizer.sep_token_id)], 1)
        out[start:start + n] = model(input_ids=inputs, attention_mask=torch.ones_like(inputs)).last_hidden_state[:, position].numpy()
    return out


def sif_weights(tokenizer, counts):
    total = sum(counts.values())
    weights = np.array([SIF / (SIF + counts.get(i, 0) / total) for i in range(len(tokenizer.vocab))], dtype=np.float32)
    for name in SPECIAL:
        weights[tokenizer.vocab[name]] = 0
    return weights


class Static:
    """Weighted mean of token vectors, optionally after PCA; [keep] limits the vocabulary like the app asset does."""

    def __init__(self, tokenizer, table, counts, dims=None, keep=None):
        self.tokenizer = tokenizer
        self.weights = sif_weights(tokenizer, counts)
        self.mean = table.mean(axis=0)
        centred = table - self.mean
        if dims and dims < table.shape[1]:
            _, _, vt = np.linalg.svd(centred[np.array(sorted(counts))], full_matrices=False)
            self.basis = vt[:dims].T
        else:
            self.basis = np.eye(table.shape[1], dtype=np.float32)
        self.table = centred @ self.basis
        self.keep = keep

    def ids(self, text):
        ids = self.tokenizer(text, add_special_tokens=False, truncation=True, max_length=4096)["input_ids"]
        return ids if self.keep is None else [i for i in ids if i in self.keep]

    def encode(self, texts):
        out = np.zeros((len(texts), self.table.shape[1]), dtype=np.float32)
        for row, text in enumerate(texts):
            ids = self.ids(text)
            if ids:
                w = self.weights[ids]
                v = (w[:, None] * self.table[ids]).sum(axis=0)
                norm = np.linalg.norm(v)
                out[row] = v / norm if norm else v
        return out


def stem(word):
    return word[:6]


def bm25(docs, k1=1.2, b=0.75):
    """Keyword baseline: BM25 over lower-cased words cut to six letters (a crude Russian stemmer)."""
    tokenized = [[stem(w) for w in re.findall(r"\w+", d.lower())] for d in docs]
    df = Counter(t for doc in tokenized for t in set(doc))
    n, avg = len(docs), sum(map(len, tokenized)) / len(docs)
    postings = defaultdict(list)
    for j, doc in enumerate(tokenized):
        for t, c in Counter(doc).items():
            postings[t].append((j, c * (k1 + 1) / (c + k1 * (1 - b + b * len(doc) / avg))))

    def search(query):
        scores = np.zeros(n, dtype=np.float32)
        for t in {stem(w) for w in re.findall(r"\w+", query.lower())}:
            idf = math.log(1 + (n - df[t] + 0.5) / (df[t] + 0.5)) if t in df else 0
            for j, s in postings.get(t, []):
                scores[j] += idf * s
        return scores
    return search


def metrics(scores, relevant):
    order = np.argsort(-scores, kind="stable")
    hits = np.isin(order[:50], relevant)
    ideal = sum(1 / math.log2(k + 2) for k in range(min(len(relevant), 10)))
    return dict(r10=hits[:10].sum() / len(relevant), r50=hits.sum() / len(relevant),
                ndcg10=sum(1 / math.log2(k + 2) for k in range(10) if hits[k]) / ideal)


def topics(ids):
    facts = json.loads((ASSETS / "film-facts.json").read_text(encoding="utf-8"))
    position = {m: j for j, m in enumerate(ids)}
    films = defaultdict(list)
    for movie, fact in facts.items():
        if int(movie) in position:
            for t in fact.get("topics", []):
                films[t].append(position[int(movie)])
    return {t: np.array(j) for t, j in sorted(films.items()) if len(j) >= MIN_FILMS}


def corpus_counts(tokenizer, texts):
    counts = Counter()
    for text in texts:
        counts.update(tokenizer(text, add_special_tokens=False, truncation=True, max_length=4096)["input_ids"])
    return counts


def query_sets(labels):
    """Topic labels themselves, and hand-written paraphrases that avoid the label's words (search-paraphrases.json)."""
    paraphrases = json.loads((ROOT / "research/search-paraphrases.json").read_text(encoding="utf-8"))["queries"]
    return {"topics": {t: t for t in labels},
            "paraphrases": {q: t for q, t in paraphrases.items() if t in labels}}


def fused(keyword, dense, weight):
    """BM25 divided by its best score for the query, plus [weight] × cosine."""
    def search(query):
        k = keyword(query)
        top = k.max()
        return (k / top if top > 0 else k) + weight * dense(query)
    return search


def evaluate(args):
    tokenizer = AutoTokenizer.from_pretrained(MODEL)
    model = AutoModel.from_pretrained(MODEL).eval()
    torch.set_num_threads(args.threads)
    plots = read_plots(ASSETS / "film-plots")
    ids, texts = list(plots), list(plots.values())
    stored = np.load(OUT / "plot-vectors.npz")
    assert list(stored["ids"]) == ids
    full_docs = stored["vectors"].astype(np.float32)
    relevant = topics(ids)
    sets = query_sets(list(relevant))
    queries = sorted({q for qs in sets.values() for q in qs})
    counts = corpus_counts(tokenizer, texts)
    keyword = bm25(texts)
    full_q = dict(zip(queries, encode(queries, tokenizer, model)))
    full = lambda q: full_docs @ full_q[q]
    table = token_vectors(tokenizer, model, 1)
    keep = {i for i, c in counts.items() if c >= 2} | {i for t, i in tokenizer.vocab.items() if len(t.removeprefix("##")) == 1}
    systems = {"keyword BM25": keyword, "rubert-tiny2": full}
    for dims in (312, 128):
        static = Static(tokenizer, table, counts, dims, keep)
        docs, qs = static.encode(texts), dict(zip(queries, static.encode(queries)))
        systems[f"static d{dims}"] = lambda q, _d=docs, _v=qs: _d @ _v[q]
    for weight in (0.25, 0.5, 1.0):
        systems[f"BM25 + {weight} × rubert-tiny2"] = fused(keyword, full, weight)
        systems[f"BM25 + {weight} × static d128"] = fused(keyword, systems["static d128"], weight)
    result = {"model": MODEL, "films": len(ids), "min_films": MIN_FILMS, "static_vocab": len(keep),
              "queries": {k: len(v) for k, v in sets.items()}, "systems": {}}
    for name, search in systems.items():
        result["systems"][name] = {}
        for set_name, qs in sets.items():
            rows = [metrics(search(q), relevant[t]) for q, t in qs.items()]
            summary = {k: round(float(np.mean([r[k] for r in rows])), 4) for k in rows[0]}
            result["systems"][name][set_name] = summary
            print(f"{set_name:<12} {name:<32} r@10 {summary['r10']:.4f}  r@50 {summary['r50']:.4f}  nDCG@10 {summary['ndcg10']:.4f}",
                  flush=True)
    result["examples"] = {q: {name: [ids[j] for j in np.argsort(-systems[name](q))[:5]]
                              for name in ("keyword BM25", "rubert-tiny2", "static d128")}
                          for q in list(sets["paraphrases"])[:6]}
    (OUT / "search-evaluation.json").write_text(json.dumps(result, ensure_ascii=False, indent=1), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["evaluate"])
    parser.add_argument("--threads", type=int, default=6)
    args = parser.parse_args()
    evaluate(args)


if __name__ == "__main__":
    main()
