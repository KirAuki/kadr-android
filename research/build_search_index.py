"""Plot search index for the catalogue: BM25 over the plots the app ships (film-plots/*.tsv). Run after build_content.py:

    py -3 research/build_search_index.py

Writes app/src/main/assets/plot-index.bin, read by PlotSearch.kt, and research/local/plot-search-parity.json, the
expected results that PlotSearchTest compares the Kotlin port with. Deterministic for given plots.

A word is a run of letters and digits, lower-cased, ё as е, cut to its first STEM characters: a crude Russian stemmer.
On Wikidata topics as queries (search_model.py) five characters gave the best nDCG@10 (0.157; 4: 0.144, 6: 0.154,
7: 0.141, whole words: 0.100) and the smallest index of the useful lengths.

Format, big-endian: b"KPS1", u8 STEM, i32 films, films × i32 MovieLens ID, films × u16 words in the plot, i32 stems,
then per stem in sorted order: u8 byte length, UTF-8 bytes, varint films, and per film: varint index delta, u8 count.
"""
import json
import math
import struct
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
STEM = 5
K1, B = 1.2, 0.75  # mirror PlotSearch.kt
CHECKS = ("путешествие во времени", "инопланетяне нападают на Землю", "маньяк убивает одну жертву за другой",
          "Ёлка", "мафия и гангстеры", "робот", "Нью-Йорк 1920-х", "zzzz", "")


def words(text):
    """Runs of letters and decimal digits (Char.isLetter / isDigit in Kotlin), lower-cased, ё → е, cut to STEM."""
    out, current = [], []
    for ch in text.lower().replace("ё", "е") + " ":
        if ch.isalpha() or ch.isdecimal():
            current.append(ch)
        elif current:
            out.append("".join(current)[:STEM])
            current = []
    return out


def read_plots(folder):
    plots = {}
    for path in sorted(folder.glob("*.tsv")):
        for line in path.read_text(encoding="utf-8").splitlines():
            movie, _, text = line.split("\t", 2)
            plots[int(movie)] = text.replace("\\n", "\n")
    return dict(sorted(plots.items()))


def varint(n):
    out = bytearray()
    while True:
        byte = n & 0x7F
        n >>= 7
        out.append(byte | (0x80 if n else 0))
        if not n:
            return bytes(out)


class Index:
    def __init__(self, plots):
        self.ids = list(plots)
        docs = [Counter(words(text)) for text in plots.values()]
        self.lengths = [sum(d.values()) for d in docs]
        self.postings = {}
        for j, doc in enumerate(docs):
            for stem, count in doc.items():
                self.postings.setdefault(stem, []).append((j, min(count, 255)))
        self.average = sum(self.lengths) / len(self.lengths)

    def search(self, query, count=20):
        n, scores = len(self.ids), {}
        for stem in sorted(set(words(query))):
            rows = self.postings.get(stem)
            if not rows:
                continue
            idf = math.log(1 + (n - len(rows) + 0.5) / (len(rows) + 0.5))
            for j, c in rows:
                norm = 1 - B + B * self.lengths[j] / self.average
                scores[j] = scores.get(j, 0.0) + idf * c * (K1 + 1) / (c + K1 * norm)
        best = sorted(scores, key=lambda j: (-scores[j], j))[:count]
        return [[self.ids[j], scores[j]] for j in best]

    def write(self, path):
        out = bytearray(b"KPS1") + struct.pack(">Bi", STEM, len(self.ids))
        out += struct.pack(f">{len(self.ids)}i", *self.ids)
        out += struct.pack(f">{len(self.ids)}H", *self.lengths)
        out += struct.pack(">i", len(self.postings))
        for stem in sorted(self.postings):
            raw = stem.encode("utf-8")
            out += struct.pack(">B", len(raw)) + raw + varint(len(self.postings[stem]))
            previous = 0
            for j, c in self.postings[stem]:
                out += varint(j - previous) + struct.pack(">B", c)
                previous = j
        path.write_bytes(bytes(out))
        return len(out)


def main():
    index = Index(read_plots(ASSETS / "film-plots"))
    size = index.write(ASSETS / "plot-index.bin")
    checks = [{"query": q, "top": index.search(q)} for q in CHECKS]
    (ROOT / "research/local/plot-search-parity.json").write_text(json.dumps(checks, ensure_ascii=False), encoding="utf-8")
    print(json.dumps({"films": len(index.ids), "stems": len(index.postings), "bytes": size}))


if __name__ == "__main__":
    main()
