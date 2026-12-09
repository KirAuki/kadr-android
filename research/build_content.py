"""Build the offline content assets from research/local/content-cache (run fetch_content.py first).

Writes, in app/src/main/assets:
  film-facts.json   existing facts plus people in credit order: [[qid, name, d|w|a], ...] and topics;
  film-plots.tsv    one plot per film: Russian «Сюжет» section, else English «Plot», else the Russian lead;
  film-similar.json nearest films by plot text, people and Wikidata topics, computed without any ratings.
Deterministic for a given cache.
"""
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


LINK_NAMESPACES = r"(?:File|Image|Category|Файл|Изображение|Категория)"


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


def article_texts(films):
    return {key: plain(text) for key, text in source.all_wikitexts(films).items()}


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


def cosine_neighbors(vectors):
    postings = defaultdict(list)
    for i, vector in vectors.items():
        for f, v in vector.items():
            postings[f].append((i, v))
    out = {}
    for i, vector in vectors.items():
        scores = defaultdict(float)
        for f, v in vector.items():
            for j, w in postings[f]:
                if j != i:
                    scores[j] += v * w
        out[i] = scores
    return out


def main():
    facts = json.loads((ASSETS / "film-facts.json").read_bytes())
    by_qid = {f["qid"]: int(i) for i, f in facts.items() if "qid" in f}
    qids = sorted(by_qid)
    films = {}
    for start in range(0, len(qids), 50):
        films.update(source.wikidata(qids[start:start + 50], "claims|sitelinks")["entities"])
    names = source.people_labels(films)
    texts = article_texts(films)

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
        ru = texts.get(("ru", links["ruwiki"]["title"]), "") if "ruwiki" in links else ""
        en = texts.get(("en", links["enwiki"]["title"]), "") if "enwiki" in links else ""
        ru_plot, en_plot = section(ru, PLOT_HEADINGS["ru"]), section(en, PLOT_HEADINGS["en"])
        if len(ru_plot) >= 200:
            plots[movie] = ("ru", ru_plot)
        elif len(en_plot) >= 200:
            plots[movie] = ("en", en_plot)
        elif len(lead(ru)) >= 150:
            plots[movie] = ("ru", lead(ru).split("\n")[0])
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

    channels = {"text": cosine_neighbors(tfidf(text_docs)), "people": cosine_neighbors(tfidf(people_docs)),
                "meta": cosine_neighbors(tfidf(meta_docs))}
    edges = {}
    for movie in sorted(int(i) for i in facts):
        combined = defaultdict(float)
        for name, weight in CHANNELS.items():
            for other, score in channels[name].get(movie, {}).items():
                combined[other] += weight * score
        best = sorted(((o, s) for o, s in combined.items() if s >= MIN_SIMILARITY), key=lambda e: (-e[1], e[0]))[:NEIGHBORS]
        if best:
            edges[str(movie)] = [[o, round(s, 5)] for o, s in best]

    with open(ASSETS / "film-plots.tsv", "w", encoding="utf-8", newline="\n") as out:
        for movie in sorted(plots):
            language, text = plots[movie]
            out.write(f"{movie}\t{language}\t" + shorten(text).replace("\t", " ").replace("\n", "\\n") + "\n")
    payload = json.dumps(edges, separators=(",", ":"), sort_keys=True)
    (ASSETS / "film-similar.json").write_text(json.dumps(
        {"version": hashlib.sha256(payload.encode()).hexdigest()[:12], "channels": CHANNELS, "edges": edges},
        separators=(",", ":")), encoding="utf-8")
    (ASSETS / "film-facts.json").write_text(json.dumps(facts, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    print(json.dumps({"films": len(films), "people": sum("people" in f for f in facts.values()),
                      "plots": Counter(lang for lang, _ in plots.values()), "text_docs": len(text_docs),
                      "edges": sum(len(r) for r in edges.values()), "with_edges": len(edges)}, ensure_ascii=False))


if __name__ == "__main__":
    main()
