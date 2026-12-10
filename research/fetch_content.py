"""Download people, topics and article texts for the catalogue into research/local/content-cache.

    py -3 research/fetch_content.py [--facts research/local/stand-content/film-facts.json]

Sources: Wikidata entities (CC0) for the film QIDs stored in the facts file (default app/src/main/assets/film-facts.json),
and the wikitext of the Russian and English Wikipedia articles they link to (CC BY-SA 4.0). Wikimedia throttles bursts
with HTTP 429, so all requests run one at a time with a pause, articles come 50 per request, and every response is
cached by URL hash. Film entities and articles are also kept one per file in research/local/content-items, so a larger
catalogue downloads only what is new; a second run works offline, and build_content.py never touches the network.
"""
import hashlib
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FACTS = ROOT / "app/src/main/assets/film-facts.json"
CACHE = ROOT / "research/local/content-cache"
ITEMS = ROOT / "research/local/content-items"
AGENT = "KadrAcademicCatalog/0.7 (student film metadata research; offline catalogue snapshot)"
OFFLINE = "--offline" in sys.argv
PAUSE = 1.5

# Film statements kept from Wikidata: cast, voice cast, directors, screenwriters, topics, genres, series,
# narrative universe and source work.
FILM_PROPS = ("P161", "P725", "P57", "P58", "P921", "P136", "P179", "P1080", "P144")


def slim(data):
    """Keeps only the statement values and labels used later; full entities with references weigh ~100 KB each."""
    for entity in data.get("entities", {}).values():
        if "claims" in entity:
            entity["claims"] = {prop: [{"rank": s.get("rank"), "mainsnak": {"datavalue": s["mainsnak"]["datavalue"]}}
                                       for s in statements if "datavalue" in s["mainsnak"]]
                                for prop, statements in entity["claims"].items() if prop in FILM_PROPS}
        for key in [k for k in entity if k not in ("id", "claims", "sitelinks", "labels")]:
            del entity[key]
    return data


def get(url):
    path = CACHE / (hashlib.sha256(url.encode()).hexdigest() + ".json")
    try:
        data = json.loads(path.read_bytes()) if path.exists() else None
    except json.JSONDecodeError:  # interrupted write
        path.unlink()
        data = None
    if data is not None:
        if path.stat().st_size > 1_000_000 and "entities" in data:
            path.write_text(json.dumps(slim(data), ensure_ascii=False), encoding="utf-8")
        return data if "entities" not in data else slim(data)
    if OFFLINE:
        return None
    request = urllib.request.Request(url, headers={"User-Agent": AGENT, "Accept": "application/json"})
    for attempt in range(8):
        try:
            with urllib.request.urlopen(request, timeout=90) as response:
                data = json.load(response)
            time.sleep(PAUSE)
            if "entities" in data:
                data = slim(data)
            path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
            return data
        except (urllib.error.URLError, TimeoutError) as error:
            if attempt == 7:
                raise
            throttled = isinstance(error, urllib.error.HTTPError) and error.code == 429
            delay = error.headers.get("Retry-After", "") if isinstance(error, urllib.error.HTTPError) else ""
            wait = max(int(delay) if delay.isdigit() else 0, 30 * (attempt + 1) if throttled else 5 * (attempt + 1))
            print(f"  {getattr(error, 'code', error)}; waiting {wait} s", flush=True)
            time.sleep(min(wait, 600))


def wikidata(ids, props):
    query = {"action": "wbgetentities", "ids": "|".join(ids), "props": props, "format": "json",
             "languages": "ru|en", "sitefilter": "ruwiki|enwiki"}
    return get("https://www.wikidata.org/w/api.php?" + urllib.parse.urlencode(query)) or {"entities": {}}


def item_path(kind, key):
    digest = hashlib.sha256(key.encode()).hexdigest()
    return ITEMS / kind / digest[:2] / (digest + ".json")


def items(kind, keys, fetch, batch=50):
    """{key: value} for [keys], one cached file per key. Missing keys are fetched in their sorted order, [batch] at a
    time; fetch(chunk) returns {key: value} (absent key = nothing found) or None when offline without a cached answer."""
    missing = [k for k in keys if not item_path(kind, k).exists()]
    for start in range(0, len(missing), batch):
        chunk = missing[start:start + batch]
        found = fetch(chunk)
        if found is None:
            continue
        for key in chunk:
            path = item_path(kind, key)
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps({"key": key, "value": found.get(key)}, ensure_ascii=False), encoding="utf-8")
        if not OFFLINE and (start // batch) % 20 == 0:
            print(kind, min(start + batch, len(missing)), "/", len(missing), "new", flush=True)
    out = {}
    for key in keys:
        path = item_path(kind, key)
        if path.exists():
            value = json.loads(path.read_bytes())["value"]
            if value is not None:
                out[key] = value
    return out


def stored(kind, key):
    """The cached value of one item, or None: lets a caller read articles one at a time instead of all at once."""
    path = item_path(kind, key)
    return json.loads(path.read_bytes())["value"] if path.exists() else None


def labels(ids):
    """Russian and English labels, 50 entities per wbgetentities call; returns {qid: {"labels": ...}}."""
    out = {}
    for start in range(0, len(ids), 50):
        out.update(wikidata(ids[start:start + 50], "labels")["entities"])
    return out


def post(url, body, pause=65):
    """Cached POST for the SPARQL endpoint, which currently allows about one query a minute."""
    path = CACHE / (hashlib.sha256((url + "\n" + body).encode()).hexdigest() + ".json")
    if path.exists():
        return json.loads(path.read_bytes())
    if OFFLINE:
        return None
    request = urllib.request.Request(url, data=body.encode(), headers={
        "User-Agent": AGENT, "Accept": "application/sparql-results+json", "Content-Type": "application/x-www-form-urlencoded"})
    for attempt in range(6):
        try:
            with urllib.request.urlopen(request, timeout=180) as response:
                data = json.load(response)
            path.write_text(json.dumps(data, ensure_ascii=False), encoding="utf-8")
            time.sleep(pause)
            return data
        except (urllib.error.URLError, TimeoutError) as error:
            if attempt == 5:
                raise
            print(f"  {getattr(error, 'code', error)}; waiting {120 * (attempt + 1)} s", flush=True)
            time.sleep(120 * (attempt + 1))


def displayed_people(films):
    """QIDs whose names the app shows: directors, writers, the first cast and voice cast, topics."""
    need = set()
    for entity in films.values():
        ids = lambda prop: claim_ids(entity, prop)
        need.update(ids("P57")[:4]); need.update(ids("P58")[:6]); need.update((ids("P161") + ids("P725"))[:16])
        need.update(ids("P921")[:4])
    return sorted(need)


def cached_labels():
    """Labels from every cached response, whichever API returned them."""
    out = {}
    for path in CACHE.glob("*.json"):
        with open(path, "rb") as file:
            if file.read(16).startswith(b'{"batchcomplete'):  # article texts: large and without labels
                continue
        data = json.loads(path.read_bytes())
        for qid, entity in data.get("entities", {}).items():
            if "claims" not in entity and entity.get("labels"):
                out[qid] = entity
        for row in data.get("results", {}).get("bindings", []):
            if "item" in row:
                entry = out.setdefault(row["item"]["value"].rsplit("/", 1)[-1], {"labels": {}})
                for language in ("ru", "en"):
                    if language in row:
                        entry["labels"][language] = {"value": row[language]["value"]}
    return out


def people_labels(films, chunk=2000):
    """Labels of displayed people: what the cache has, plus SPARQL batches of [chunk] for the people it lacks."""
    names = cached_labels()
    need = [q for q in displayed_people(films) if q not in names]
    for start in range(0, len(need), chunk):
        batch = need[start:start + chunk]
        query = ("SELECT ?item ?ru ?en WHERE { VALUES ?item { " + " ".join("wd:" + q for q in batch) + " } "
                 'OPTIONAL { ?item rdfs:label ?ru FILTER(LANG(?ru)="ru") } OPTIONAL { ?item rdfs:label ?en FILTER(LANG(?en)="en") } }')
        data = post("https://query.wikidata.org/sparql", urllib.parse.urlencode({"query": query, "format": "json"}))
        for row in (data or {}).get("results", {}).get("bindings", []):
            entry = names.setdefault(row["item"]["value"].rsplit("/", 1)[-1], {"labels": {}})
            for language in ("ru", "en"):
                if language in row:
                    entry["labels"][language] = {"value": row[language]["value"]}
        if not OFFLINE:
            print("labels", min(start + chunk, len(need)), "/", len(need), flush=True)
    return names


def wikitexts(site, titles):
    """Current wikitext of up to 50 articles in one request, keyed by the requested title (redirects followed);
    None when offline without a cached answer."""
    query = {"action": "query", "prop": "revisions", "rvprop": "content", "rvslots": "main", "redirects": 1,
             "titles": "|".join(titles), "format": "json", "formatversion": 2}
    data = get(f"https://{site}.wikipedia.org/w/api.php?" + urllib.parse.urlencode(query))
    if data is None:
        return None
    result = data.get("query", {})
    alias = {}
    for step in result.get("normalized", []) + result.get("redirects", []):
        alias[step["from"]] = step["to"]
    texts = {}
    for page in result.get("pages", []):
        revisions = page.get("revisions")
        if revisions:
            texts[page["title"]] = revisions[0]["slots"]["main"]["content"]
    out = {}
    for title in titles:
        final = title
        for _ in range(3):
            final = alias.get(final, final)
        if final in texts:
            out[title] = texts[final]
    return out


def article_pages(films):
    """Sorted titles per wiki: the first run over a catalogue requests the same 50-title batches as before."""
    return {site: sorted({e["sitelinks"][site + "wiki"]["title"] for e in films.values() if site + "wiki" in e.get("sitelinks", {})})
            for site in ("ru", "en")}


def all_wikitexts(films):
    out = {}
    for site, titles in article_pages(films).items():
        for title, text in items(site + "wiki", titles, lambda chunk, site=site: wikitexts(site, chunk)).items():
            out[(site, title)] = text
    return out


def claim_ids(entity, prop):
    out = []
    for statement in entity.get("claims", {}).get(prop, []):
        value = statement["mainsnak"].get("datavalue", {}).get("value")
        if isinstance(value, dict) and "id" in value and statement.get("rank") != "deprecated":
            out.append(value["id"])
    return out


def fetch_entities(qids):
    query = {"action": "wbgetentities", "ids": "|".join(qids), "props": "claims|sitelinks", "format": "json",
             "languages": "ru|en", "sitefilter": "ruwiki|enwiki"}
    data = get("https://www.wikidata.org/w/api.php?" + urllib.parse.urlencode(query))
    return None if data is None else data.get("entities", {})


def film_entities(facts_path=FACTS):
    """Statements and sitelinks of the films in a facts file, {qid: entity}."""
    facts = json.loads(Path(facts_path).read_bytes())
    return items("entities", sorted({f["qid"] for f in facts.values() if "qid" in f}), fetch_entities)


def main():
    CACHE.mkdir(parents=True, exist_ok=True)
    facts = sys.argv[sys.argv.index("--facts") + 1] if "--facts" in sys.argv else FACTS
    films = film_entities(facts)
    print("films", len(films), flush=True)
    texts = all_wikitexts(films)
    print("articles", len(texts), flush=True)
    print("people", len(people_labels(films)), flush=True)
    print("done", flush=True)


if __name__ == "__main__":
    main()
