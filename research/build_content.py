"""Build the offline content assets from research/local/content-cache (run fetch_content.py first).

Writes, in app/src/main/assets:
  film-facts.json   existing facts plus people in credit order: [[qid, name, d|w|a], ...] and topics;
  film-plots/NN.tsv one plot per film, split into 64 files by film ID modulo 64, so the app reads one small file for a
                    card: Russian «Сюжет» section, else English «Plot», else the Russian lead;
  film-similar.json nearest films by plot text, people and Wikidata topics, computed without any ratings.
Deterministic for a given cache. For the research stand, read and write another folder instead of the assets:

    py -3 research/build_content.py --dir research/local/stand-content

Plot vectors (embed_plots.py) form a channel "plot" with --plot-neighbors; give it a weight with --channels.
--similar-only writes just the edges to another file and leaves the assets alone, for experiments:

    py -3 research/build_content.py --plot-neighbors research/local/vectors/app/plot-neighbors.json \
        --channels text=0.5,plot=0.5,people=0.3,meta=0.2 --similar-only x.json
"""
import argparse
import hashlib
import json
import math
import re
from collections import Counter, defaultdict
from pathlib import Path

import fetch_content as source

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
source.OFFLINE = True

MAX_CAST, MAX_WRITERS, MAX_TOPICS = 12, 4, 4
PLOT_CHARS = 1500
PLOT_FILES = 64  # mirrors PLOT_FILES in FilmCatalog.kt
# «Ромео и Джульетта (фильм, 1996)» -> «Ромео и Джульетта»: the disambiguation suffix of a Russian article title.
RU_TITLE_SUFFIX = re.compile(r"\s*\([^()]*(?:фильм|мультфильм|сериал|аниме)[^()]*\)$", re.I)
# English sentence -> Russian machine translation, written by translate_plots.py. A plot whose every sentence is in the
# table is stored with language "mt"; the app labels it as a machine translation of English Wikipedia.
TRANSLATIONS = ROOT / "research/local/translations-en-ru.json"
ABBREVIATIONS = ("Mr.", "Mrs.", "Ms.", "Dr.", "St.", "Jr.", "Sr.", "Prof.", "Lt.", "Sgt.", "Capt.", "Col.", "Gen.",
                 "U.S.", "U.K.", "vs.", "No.", "Mt.", "Ft.")
NEIGHBORS, MIN_SIMILARITY = 20, 0.04
CHANNELS = {"text": 0.5, "people": 0.3, "meta": 0.2}
PLOT_HEADINGS = {"ru": ("сюжет", "синопсис", "сюжет фильма", "содержание"),
                 "en": ("plot", "synopsis", "plot summary", "premise", "story")}
STOP = set("""a about above after again against all also an and any are as at be because been before being below between
both but by can could did do does doing down during each few for from further had has have having he her here hers
herself him himself his how i if in into is it its itself just me more most my no nor not now of off on once only or
other our ours out over own same she should so some such than that the their theirs them themselves then there these
they this those through to too under until up very was we were what when where which while who whom why will with you
your film films movie story one two three back away later however find finds found take takes get gets go goes make
makes tells told become becomes begins meanwhile soon eventually after first new last time years year day night""".split())


def label(entities, qid):
    labels = entities.get(qid, {}).get("labels", {})
    return (labels.get("ru") or labels.get("en") or {}).get("value")


def section(text, names):
    """Body of the first level-2 section whose heading is one of [names], without nested headings."""
    lines, out, inside = text.split("\n"), [], False
    for line in lines:
        heading = re.fullmatch(r"(=+)\s*(.*?)\s*\1", line.strip())
        if heading:
            if inside and len(heading.group(1)) <= 2:
                break
            if len(heading.group(1)) == 2 and heading.group(2).lower() in names:
                inside = True
            continue
        if inside and line.strip():
            out.append(line.strip())
    return "\n".join(out)


def lead(text):
    return text.split("\n==", 1)[0].strip()


def shorten(text, limit=PLOT_CHARS):
    if len(text) <= limit:
        return text
    cut = text[:limit]
    end = max(cut.rfind(". "), cut.rfind(".\n"), cut.rfind("! "), cut.rfind("? "))
    return (cut[:end + 1] if end > limit // 2 else cut.rsplit(" ", 1)[0] + "…").strip()


def sentences(paragraph):
    """English sentences of a paragraph; a split after a title such as «Dr.» or an initial is undone."""
    out = []
    for piece in re.split(r"(?<=[.!?…])\s+(?=[\"“'(\[A-Z0-9])", paragraph.strip()):
        if out and (out[-1].endswith(ABBREVIATIONS) or re.search(r"(?:^|\s)[A-Z]\.$", out[-1])):
            out[-1] += " " + piece
        elif piece:
            out.append(piece)
    return out


def load_translations():
    return json.loads(TRANSLATIONS.read_text(encoding="utf-8"))["sentences"] if TRANSLATIONS.exists() else {}


def translated(text, table):
    """Russian text when every sentence of [text] has a translation, else None. Paragraph breaks are kept."""
    paragraphs = []
    for paragraph in text.split("\n"):
        parts = sentences(paragraph)
        if any(s not in table for s in parts):
            return None
        paragraphs.append(" ".join(table[s] for s in parts))
    return "\n".join(paragraphs)


LINK_NAMESPACES =r"(?:File|Image|Category|Файл|Изображение|Категория)"


def plain(wikitext):
    """Readable text of an article: templates, references, tables, files and markup removed; headings kept."""
    t = re.sub(r"<!--.*?-->", "", wikitext, flags=re.S)
    t = re.sub(r"<ref[^>]*/>", "", t)
    t = re.sub(r"<ref[^>]*>.*?</ref>", "", t, flags=re.S)
    previous = None
    while previous != t:  # innermost templates first, so nested ones disappear too
        previous = t
        t = re.sub(r"\{\{[^{}]*\}\}", "", t)
    t = re.sub(r"\{\|.*?\|\}", "", t, flags=re.S)
    previous = None
    while previous != t:
        previous = t
        t = re.sub(r"\[\[" + LINK_NAMESPACES + r":[^\[\]]*(?:\[\[[^\[\]]*\]\][^\[\]]*)*\]\]", "", t, flags=re.I)
    t = re.sub(r"\[\[(?:[^\[\]|]*\|)?([^\[\]]*)\]\]", r"\1", t)
    t = re.sub(r"\[https?://[^\s\]]+ ?([^\]]*)\]", r"\1", t)
    t = re.sub(r"'{2,}", "", t)
    t = re.sub(r"<[^>]+>", "", t)
    t = t.replace("&nbsp;", " ").replace("&mdash;", "—").replace("&ndash;", "–").replace("&amp;", "&")
    t = t.replace("\u0301", "")  # stress marks of Russian articles
    t = re.sub(r"\(\s*[,;]?\s*\)", "", t)  # brackets left empty by removed templates
    t = re.sub(r"\(\s*[,;]\s*", "(", t)
    t = re.sub(r" +([,.;:])", r"\1", t)
    lines = []
    for line in t.split("\n"):
        line = re.sub(r"\s+", " ", line).strip()
        if line.startswith("=") or (line and not line.startswith(("*", "#", ":", ";", "|", "!", "{", "}"))):
            lines.append(line)
    return "\n".join(lines)


def article(site, links):
    """Plain text of the film's article in [site] Wikipedia, read from the item cache only when needed."""
    link = links.get(site + "wiki")
    text = source.stored(site + "wiki", link["title"]) if link else None
    return plain(text) if text else ""


def words(text):
    tokens = [w for w in re.findall(r"[a-z]{3,}", text.lower()) if w not in STOP]
    # A crude suffix strip merges plural and verb forms; good enough for nearest-neighbour cues.
    return [re.sub(r"(ing|ed|es|s)$", "", w) if len(w) > 5 else w for w in tokens]


def tfidf(docs):
    """docs: id -> Counter of features. Returns id -> {feature: weight} normalised to unit length."""
    df = Counter(f for features in docs.values() for f in features)
    n = len(docs)
    out = {}
    for i, features in docs.items():
        vector = {f: (1 + math.log(c)) * math.log(n / df[f]) for f, c in features.items() if 1 < df[f] < n * 0.1}
        norm = math.sqrt(sum(v * v for v in vector.values()))
        if norm:
            out[i] = {f: v / norm for f, v in vector.items()}
    return out


def postings(vectors):
    out = defaultdict(list)
    for i, vector in vectors.items():
        for f, v in vector.items():
            out[f].append((i, v))
    return out


def cosine_scores(i, vector, index):
    """Cosine of film [i] with every film sharing a feature. Scores of one film at a time: keeping them for all films
    of a 28k catalogue took over 40 GB."""
    scores = defaultdict(float)
    for f, v in vector.items():
        for j, w in index[f]:
            if j != i:
                scores[j] += v * w
    return scores


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dir", default=str(ASSETS), help="folder with film-facts.json; the outputs go there too")
    parser.add_argument("--plot-neighbors", help="plot-neighbors.json of embed_plots.py: channel \"plot\"")
    parser.add_argument("--channels", help="channel weights, e.g. text=0.5,plot=0.5,people=0.3,meta=0.2")
    parser.add_argument("--similar-only", help="write only the edges, to this file")
    args = parser.parse_args()
    out_dir = Path(args.dir)
    channels = dict(CHANNELS)
    if args.channels:
        channels = {k: float(v) for k, v in (pair.split("=") for pair in args.channels.split(","))}
    dense = None
    if args.plot_neighbors:
        dense = json.loads(Path(args.plot_neighbors).read_text())
        dense = {"model": dense["model"], "edges": {int(k): v for k, v in dense["edges"].items()}}
    facts = json.loads((out_dir / "film-facts.json").read_bytes())
    by_qid = {f["qid"]: int(i) for i, f in facts.items() if "qid" in f}
    films = source.film_entities(out_dir / "film-facts.json")
    names = source.people_labels(films)

    plots, text_docs, people_docs, meta_docs = {}, {}, {}, {}
    for qid, entity in films.items():
        movie = by_qid.get(qid)
        if movie is None:
            continue
        fact = facts[str(movie)]
        fact.pop("director", None)
        ids = lambda prop: source.claim_ids(entity, prop)
        credits, seen = [], set()
        for role, prop, limit in (("d", "P57", 4), ("w", "P58", MAX_WRITERS), ("a", "P161", MAX_CAST), ("a", "P725", MAX_CAST)):
            taken = 0
            for person in ids(prop):
                name = label(names, person)
                if name and (person, role) not in seen and taken < limit and not (role == "a" and len([c for c in credits if c[2] == "a"]) >= MAX_CAST):
                    credits.append([person, name, role]); seen.add((person, role)); taken += 1
        if credits:
            fact["people"] = credits
        topics = [label(names, t) for t in ids("P921")[:MAX_TOPICS]]
        if any(topics):
            fact["topics"] = [t for t in topics if t]

        links = entity.get("sitelinks", {})
        if "ru" not in fact and "ruwiki" in links:
            fact["ru"] = RU_TITLE_SUFFIX.sub("", links["ruwiki"]["title"])
        ru, en = article("ru", links), article("en", links)
        ru_plot, en_plot = section(ru, PLOT_HEADINGS["ru"]), section(en, PLOT_HEADINGS["en"])
        # Only the shortened text is kept; shorten() leaves a text within the limit unchanged.
        if len(ru_plot) >= 200:
            plots[movie] = ("ru", shorten(ru_plot))
        elif len(en_plot) >= 200:
            plots[movie] = ("en", shorten(en_plot))
        elif len(lead(ru)) >= 150:
            plots[movie] = ("ru", shorten(lead(ru).split("\n")[0]))
        text = en_plot or lead(en)
        if text:
            text_docs[movie] = Counter(words(text))
        weights = Counter()
        for role, prop, w in (("d", "P57", 3.0), ("w", "P58", 2.0)):
            for person in ids(prop):
                weights["p:" + person] += w
        for position, person in enumerate((ids("P161") + ids("P725"))[:15]):
            weights["p:" + person] += 1.5 if position < 5 else 1.0
        people_docs[movie] = weights
        meta = Counter()
        for prop, w in (("P921", 1.0), ("P136", 0.7), ("P179", 3.0), ("P1080", 3.0), ("P144", 2.0)):
            for item in ids(prop):
                meta["t:" + item] += w
        meta_docs[movie] = meta

    assert ("plot" in channels) == bool(dense), "channel plot needs --plot-neighbors and a weight"
    vectors = {"text": tfidf(text_docs), "people": tfidf(people_docs), "meta": tfidf(meta_docs)}
    del text_docs, people_docs, meta_docs
    indexes = {name: postings(v) for name, v in vectors.items()}
    edges = {}
    for movie in sorted(int(i) for i in facts):
        combined = defaultdict(float)
        for name, weight in channels.items():
            if name == "plot":
                scores = dict(dense["edges"].get(movie, []))
            elif movie in vectors[name]:
                scores = cosine_scores(movie, vectors[name][movie], indexes[name])
            else:
                continue
            for other, score in scores.items():
                if other != movie and str(other) in facts:
                    combined[other] += weight * score
        best = sorted(((o, s) for o, s in combined.items() if s >= MIN_SIMILARITY), key=lambda e: (-e[1], e[0]))[:NEIGHBORS]
        if best:
            edges[str(movie)] = [[o, round(s, 5)] for o, s in best]

    payload = json.dumps(edges, separators=(",", ":"), sort_keys=True)
    similar = json.dumps({"version": hashlib.sha256(payload.encode()).hexdigest()[:12], "channels": channels,
                          **({"plot": dense["model"]} if dense else {}), "edges": edges}, separators=(",", ":"))
    if args.similar_only:
        Path(args.similar_only).write_text(similar, encoding="utf-8")
        print(json.dumps({"edges": sum(len(r) for r in edges.values()), "with_edges": len(edges)}))
        return
    folder = out_dir / "film-plots"
    folder.mkdir(exist_ok=True)
    for old in folder.glob("*.tsv"):
        old.unlink()
    (out_dir / "film-plots.tsv").unlink(missing_ok=True)  # single-file layout of version 0.6
    table = load_translations()
    for part in range(PLOT_FILES):
        with open(folder / f"{part:02d}.tsv", "w", encoding="utf-8", newline="\n") as out:
            for movie in sorted(m for m in plots if m % PLOT_FILES == part):
                language, text = plots[movie]
                text = shorten(text).replace("\t", " ")
                if language == "en" and (russian := translated(text, table)):
                    language, text = "mt", russian
                plots[movie] = (language, text)
                out.write(f"{movie}\t{language}\t" + text.replace("\n", "\\n") + "\n")
    (out_dir / "film-similar.json").write_text(similar, encoding="utf-8")
    (out_dir / "film-facts.json").write_text(json.dumps(facts, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(json.dumps({"films": len(films), "ru_titles": sum("ru" in f for f in facts.values()),
                      "people": sum("people" in f for f in facts.values()),
                      "plots": Counter(lang for lang, _ in plots.values()), "text_docs": len(vectors["text"]),
                      "edges": sum(len(r) for r in edges.values()), "with_edges": len(edges)}, ensure_ascii=False))


if __name__ == "__main__":
    main()
