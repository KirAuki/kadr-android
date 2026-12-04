"""Refresh the optional offline film facts snapshot from Wikidata (CC0)."""
import hashlib
import json
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / "research/local"
OUT = ROOT / "app/src/main/assets/film-facts.json"
QUERY = """
SELECT DISTINCT ?id ?film ?title ?director ?country ?minutes WHERE {
  VALUES ?id { IDS }
  ?film wdt:P14449 ?id .
  OPTIONAL { ?film rdfs:label ?title FILTER(LANG(?title)="ru") }
  OPTIONAL { ?film wdt:P57/rdfs:label ?director FILTER(LANG(?director)="ru") }
  OPTIONAL { ?film wdt:P495/rdfs:label ?country FILTER(LANG(?country)="ru") }
  OPTIONAL {
    ?film p:P2047 ?statement . ?statement a wikibase:BestRank ; psv:P2047 ?duration .
    ?duration wikibase:quantityUnit wd:Q7727 ; wikibase:quantityAmount ?minutes .
  }
}
"""


def fetch(ids, cache):
    query = QUERY.replace("IDS", " ".join(f'"{i}"' for i in ids))
    path = cache / (hashlib.sha256(query.encode()).hexdigest() + ".json")
    if path.exists():
        return json.loads(path.read_bytes())
    url = "https://query.wikidata.org/sparql?" + urllib.parse.urlencode({"query": query, "format": "json"})
    request = urllib.request.Request(url, headers={
        "User-Agent": "KadrAcademicCatalog/0.4 (student film metadata research; https://www.wikidata.org/wiki/Property:P14449)",
        "Accept": "application/sparql-results+json",
    })
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                rows = json.load(response)["results"]["bindings"]
            path.write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")
            time.sleep(1)
            return rows
        except (urllib.error.URLError, TimeoutError) as error:
            if attempt == 2:
                raise
            delay = error.headers.get("Retry-After", "") if isinstance(error, urllib.error.HTTPError) else ""
            time.sleep(int(delay) if delay.isdigit() else 3 * (attempt + 1))


def main():
    envelope = json.loads((LOCAL / "ml-1m.kadr.json").read_bytes())
    ids = sorted(m[0] for m in json.loads(envelope["payload"])["movies"])
    cache = LOCAL / "wikidata-cache"
    cache.mkdir(exist_ok=True)
    facts = {}
    for start in range(0, len(ids), 160):
        grouped = {}
        for row in fetch(ids[start:start + 160], cache):
            movie = grouped.setdefault(int(row["id"]["value"]), {})
            for key, value in row.items():
                movie.setdefault(key, set()).add(value["value"])
        for i, fields in grouped.items():
            if len(fields["film"]) != 1:
                continue
            fact = {"qid": next(iter(fields["film"])).rsplit("/", 1)[-1]}
            if len(fields.get("title", ())) == 1:
                fact["ru"] = next(iter(fields["title"]))
            for field in ("director", "country"):
                if field in fields:
                    fact[field] = sorted(fields[field])
            times = {float(v) for v in fields.get("minutes", ())}
            if len(times) == 1:
                minutes = round(times.pop())
                if 1 <= minutes <= 1440:
                    fact["minutes"] = minutes
            if len(fact) > 1:
                facts[str(i)] = fact
        print(f"{min(start + 160, len(ids))}/{len(ids)}", flush=True)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    temp = OUT.with_suffix(".tmp")
    temp.write_text(json.dumps(facts, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
    temp.replace(OUT)
    print("Films", len(facts), {key: sum(key in f for f in facts.values()) for key in ("ru", "director", "country", "minutes")})


if __name__ == "__main__":
    main()
