"""Plot vectors from rubert-tiny2 (cointegrated/rubert-tiny2, MIT) and nearest films by plot meaning.

Run with the translation venv (torch, transformers, numpy), after build_content.py has written the plots:

    <venv>\\Scripts\\python.exe research/embed_plots.py                                   # the app catalogue
    <venv>\\Scripts\\python.exe research/embed_plots.py --dir research/local/stand-content

Reads <dir>/film-plots/*.tsv and writes to research/local/vectors/<name>/:
  plot-vectors.npz     ids and unit CLS vectors (float16), as the model card recommends;
  plot-neighbors.json  {id: [[other, cosine], ...]}: the NEIGHBORS nearest films after centring the vectors (subtracting
                       the mean vector, so an unrelated pair scores about 0 instead of about 0.5), cosine >= 0.
build_content.py --text-neighbors <plot-neighbors.json> uses the latter as the text channel instead of TF-IDF.
Plots are encoded in batches of similar length; memory stays under 1 GB for the 29k films of the stand.
"""
import argparse
import json
import time
from pathlib import Path

import numpy as np
import torch
from transformers import AutoModel, AutoTokenizer

MODEL = "cointegrated/rubert-tiny2"
MAX_TOKENS = 512
NEIGHBORS = 50
ROOT = Path(__file__).resolve().parents[1]


def read_plots(folder):
    plots = {}
    for path in sorted(folder.glob("*.tsv")):
        for line in path.read_text(encoding="utf-8").splitlines():
            movie, _, text = line.split("\t", 2)
            plots[int(movie)] = text.replace("\\n", "\n")
    return dict(sorted(plots.items()))


@torch.inference_mode()
def encode(texts, tokenizer, model, batch=32):
    order = sorted(range(len(texts)), key=lambda i: len(texts[i]))
    out = np.zeros((len(texts), model.config.hidden_size), dtype=np.float32)
    for start in range(0, len(order), batch):
        chunk = order[start:start + batch]
        tokens = tokenizer([texts[i] for i in chunk], padding=True, truncation=True, max_length=MAX_TOKENS,
                           return_tensors="pt")
        cls = model(**tokens).last_hidden_state[:, 0, :]
        out[chunk] = torch.nn.functional.normalize(cls, dim=1).numpy()
    return out


def neighbors(vectors, ids, k=NEIGHBORS, chunk=1024):
    centred = vectors - vectors.mean(axis=0)
    centred /= np.linalg.norm(centred, axis=1, keepdims=True)
    out = {}
    for start in range(0, len(ids), chunk):
        scores = centred[start:start + chunk] @ centred.T
        for row, i in enumerate(range(start, min(start + chunk, len(ids)))):
            scores[row, i] = -1
            best = np.argpartition(-scores[row], k)[:k]
            best = best[np.lexsort((np.array(ids)[best], -scores[row, best]))]
            out[str(ids[i])] = [[ids[j], round(float(scores[row, j]), 5)] for j in best if scores[row, j] > 0]
    return out


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dir", default=str(ROOT / "app/src/main/assets"), help="folder with film-plots/")
    parser.add_argument("--name", help="output subfolder of research/local/vectors; default app or the --dir name")
    parser.add_argument("--threads", type=int, default=6)
    args = parser.parse_args()
    folder = Path(args.dir)
    name = args.name or ("app" if folder.resolve() == (ROOT / "app/src/main/assets").resolve() else folder.name)
    out = ROOT / "research/local/vectors" / name
    out.mkdir(parents=True, exist_ok=True)
    torch.set_num_threads(args.threads)
    tokenizer = AutoTokenizer.from_pretrained(MODEL)
    model = AutoModel.from_pretrained(MODEL).eval()
    plots = read_plots(folder / "film-plots")
    ids = list(plots)
    started = time.perf_counter()
    vectors = encode(list(plots.values()), tokenizer, model)
    encoded = time.perf_counter() - started
    np.savez_compressed(out / "plot-vectors.npz", ids=np.array(ids, dtype=np.int32), vectors=vectors.astype(np.float16))
    edges = neighbors(vectors, ids)
    (out / "plot-neighbors.json").write_text(json.dumps({"model": MODEL, "edges": edges}, separators=(",", ":")))
    print(json.dumps({"films": len(ids), "encode_seconds": round(encoded, 1), "out": str(out)}))


if __name__ == "__main__":
    main()
