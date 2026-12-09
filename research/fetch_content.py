"""Download people, topics and article texts for the catalogue into research/local/content-cache.

Sources: Wikidata entities (CC0) for the film QIDs stored in app/src/main/assets/film-facts.json, and the wikitext of the
Russian and English Wikipedia articles they link to (CC BY-SA 4.0). Wikimedia throttles bursts with HTTP 429, so all
requests run one at a time with a pause, articles come 50 per request, and every response is cached by URL hash:
a second run works offline, and build_content.py never touches the network.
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
AGENT = "KadrAcademicCatalog/0.6 (student film metadata research; offline catalogue snapshot)"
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
    """Labels of displayed people: what the cache has, plus SPARQL batches of [chunk] for any batch with gaps."""
    names = cached_labels()
    need = displayed_people(films)
    for start in range(0, len(need), chunk):
        batch = need[start:start + chunk]
        if all(q in names for q in batch):
            continue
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
    """Current wikitext of up to 50 articles in one request, keyed by the requested title (redirects followed)."""
    query = {"action": "query", "prop": "revisions", "rvprop": "content", "rvslots": "main", "redirects": 1,
             "titles": "|".join(titles), "format": "json", "formatversion": 2}
    data = get(f"https://{site}.wikipedia.org/w/api.php?" + urllib.parse.urlencode(query)) or {}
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
    """Sorted titles per wiki, so the 50-title batches and their cache keys are stable between runs."""
    return {site: sorted({e["sitelinks"][site + "wiki"]["title"] for e in films.values() if site + "wiki" in e.get("sitelinks", {})})
            for site in ("ru", "en")}


def all_wikitexts(films):
    out = {}
    for site, titles in article_pages(films).items():
        for start in range(0, len(titles), 50):
            for title, text in wikitexts(site, titles[start:start + 50]).items():
                out[(site, title)] = text
            if not OFFLINE and start % 500 == 0:
                print(site, "articles", min(start + 50, len(titles)), "/", len(titles), flush=True)
    return out


def claim_ids(entity, prop):
    out = []
    for statement in entity.get("claims", {}).get(prop, []):
        value = statement["mainsnak"].get("datavalue", {}).get("value")
        if isinstance(value, dict) and "id" in value and statement.get("rank") != "deprecated":
            out.append(value["id"])
    return out


def film_entities():
    facts = json.loads(FACTS.read_bytes())
    qids = sorted({f["qid"] for f in facts.values() if "qid" in f})
    films = {}
    for start in range(0, len(qids), 50):
        films.update(wikidata(qids[start:start + 50], "claims|sitelinks")["entities"])
    return films


def main():
    CACHE.mkdir(parents=True, exist_ok=True)
    films = film_entities()
    print("films", len(films), flush=True)
    texts = all_wikitexts(films)
    print("articles", len(texts), flush=True)
    print("people", len(people_labels(films)), flush=True)
    print("done", flush=True)


if __name__ == "__main__":
    main()
