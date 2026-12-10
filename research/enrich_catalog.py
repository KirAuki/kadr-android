"""Film facts snapshot from Wikidata (CC0) for the shipped MovieLens catalogue: QID, Russian title, countries, runtime.

    py -3 research/enrich_catalog.py [--package research/local/ml-32m.kadr.json] [--out app/src/main/assets/film-facts.json]

A film is found by its MovieLens ID (P14449); when no item carries that ID, by the IMDb ID from ml-32m/links.csv
(P345). Writes app/src/main/assets/film-facts.json from scratch, so run fetch_content.py and build_content.py after it.
Responses are cached in research/local/wikidata-cache by query hash: a second run with the same films works offline.
"""
import argparse
import csv
import hashlib
import json
import time
import urllib.error
import urllib.parse
import urllib.request
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / "research/local"
OUT = ROOT / "app/src/main/assets/film-facts.json"
AGENT = "KadrAcademicCatalog/0.7 (student film metadata research; https://www.wikidata.org/wiki/Property:P14449)"
BATCH = 200
# ?via says which key matched, so a MovieLens ID match wins over an IMDb match for the same film.
QUERY = """
SELECT DISTINCT ?id ?film ?via ?title ?country ?minutes WHERE {
  VALUES (?id ?imdb) { PAIRS }
  { ?film wdt:P14449 ?id . BIND("ml" AS ?via) } UNION { ?film wdt:P345 ?imdb . BIND("imdb" AS ?via) }
  OPTIONAL { ?film rdfs:label ?title FILTER(LANG(?title)="ru") }
  OPTIONAL { ?film wdt:P495/rdfs:label ?country FILTER(LANG(?country)="ru") }
  OPTIONAL {
    ?film p:P2047 ?statement . ?statement a wikibase:BestRank ; psv:P2047 ?duration .
    ?duration wikibase:quantityUnit wd:Q7727 ; wikibase:quantityAmount ?minutes .
  }
}
"""


def fetch(pairs, cache):
    values = " ".join(f'("{i}" {json.dumps(imdb or "tt-none")})' for i, imdb in pairs)
    query = QUERY.replace("PAIRS", values)
    path = cache / (hashlib.sha256(query.encode()).hexdigest() + ".json")
    if path.exists():
        return json.loads(path.read_bytes())
    body = urllib.parse.urlencode({"query": query, "format": "json"}).encode()
    request = urllib.request.Request("https://query.wikidata.org/sparql", data=body, headers={
        "User-Agent": AGENT, "Accept": "application/sparql-results+json", "Content-Type": "application/x-www-form-urlencoded"})
    for attempt in range(6):
        try:
            with urllib.request.urlopen(request, timeout=120) as response:
                rows = json.load(response)["results"]["bindings"]
            temp = path.with_suffix(".tmp")
            temp.write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")
            temp.replace(path)
            time.sleep(1)
            return rows
        except (urllib.error.URLError, TimeoutError) as error:
            if attempt == 5:
                raise
            delay = error.headers.get("Retry-After", "") if isinstance(error, urllib.error.HTTPError) else ""
            wait = int(delay) if delay.isdigit() else 10 * (attempt + 1)
            print(f"  {getattr(error, 'code', error)}; waiting {wait} s", flush=True)
            time.sleep(wait)


def imdb_ids():
    with open(LOCAL / "ml-32m/links.csv", encoding="utf-8", newline="") as file:
        return {int(row["movieId"]): "tt" + row["imdbId"] for row in csv.DictReader(file) if row["imdbId"]}


def fact_of(fields):
    """One film's rows merged into a fact, or None when the match is ambiguous."""
    films = fields["ml"] or fields["imdb"]
    if len(films) != 1:
        return None
    film = next(iter(films))
    rows = fields["rows"][film]
    fact = {"qid": film.rsplit("/", 1)[-1]}
    titles = {r["title"] for r in rows if "title" in r}
    if len(titles) == 1:
        fact["ru"] = titles.pop()
    countries = sorted({r["country"] for r in rows if "country" in r})
    if countries:
        fact["country"] = countries
    times = {float(r["minutes"]) for r in rows if "minutes" in r}
    if len(times) == 1:
        minutes = round(times.pop())
        if 1 <= minutes <= 1440:
            fact["minutes"] = minutes
    return fact


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--package", default=str(LOCAL / "ml-32m.kadr.json"), help="catalogue whose films get facts")
    parser.add_argument("--out", default=str(OUT), help="facts file to write; the research stand uses its own folder")
    args = parser.parse_args()
    out = Path(args.out)
    envelope = json.loads(Path(args.package).read_bytes())
    ids = sorted(m[0] for m in json.loads(envelope["payload"])["movies"])
    imdb = imdb_ids()
    cache = LOCAL / "wikidata-cache"
    cache.mkdir(exist_ok=True)
    facts, via = {}, Counter()
    for start in range(0, len(ids), BATCH):
        batch = ids[start:start + BATCH]
        grouped = {i: {"ml": set(), "imdb": set(), "rows": {}} for i in batch}
        for row in fetch([(i, imdb.get(i)) for i in batch], cache):
            values = {key: value["value"] for key, value in row.items()}
            fields = grouped[int(values["id"])]
            fields[values["via"]].add(values["film"])
            fields["rows"].setdefault(values["film"], []).append(values)
        for i, fields in grouped.items():
            fact = fact_of(fields)
            if fact:
                facts[str(i)] = fact
                via["ml" if fields["ml"] else "imdb"] += 1
        print(f"{min(start + BATCH, len(ids))}/{len(ids)}", flush=True)
    out.parent.mkdir(parents=True, exist_ok=True)
    temp = out.with_suffix(".tmp")
    temp.write_text(json.dumps(facts, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    temp.replace(out)
    print("Films", len(ids), "found", len(facts), dict(via),
          {key: sum(key in f for f in facts.values()) for key in ("ru", "country", "minutes")})


if __name__ == "__main__":
    main()
