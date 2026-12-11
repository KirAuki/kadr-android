"""Look up TMDB poster and backdrop paths for every catalogue film and write them as an app asset.

    py -3 research/fetch_posters.py [--offline]

Films come from the MovieLens package (research/local/ml-32m.kadr.json, as shipped).
The MovieLens links.csv gives each film its TMDB and IMDb ids. A film is looked up by its TMDB id
(/movie/{id}, language ru-RU, so a Russian poster wins when TMDB has one) and accepted only if TMDB's
imdb_id matches the MovieLens one. MovieLens stores the TV id for series, so /movie/{id} can return an
unrelated film. Everything that does not match is resolved through /find/{imdb_id}, which also covers
series. Responses are cached one file per film in research/local/tmdb-cache, so a second run is offline.

The key is read from local.properties (tmdb.key=...). It is used here only and never ships in the APK:
the app gets only the image paths and loads https://image.tmdb.org/t/p/<size>/<path>.jpg itself.

Output: app/src/main/assets/film-images.tsv, one line per film with an image:
movieId <TAB> poster path <TAB> backdrop path. A path is stored without the leading "/" and the ".jpg".
An empty field means TMDB has no such image.
"""
import csv
import hashlib
import http.client
import json
import re
import sys
import threading
import time
import urllib.parse
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = ROOT / "research/local/ml-32m.kadr.json"
LINKS = ROOT / "research/local/ml-32m/links.csv"
CACHE = ROOT / "research/local/tmdb-cache"
OUT = ROOT / "app/src/main/assets/film-images.tsv"
OFFLINE = "--offline" in sys.argv
PATH = re.compile(r"^/([A-Za-z0-9]+)\.jpg$")


def key():
    text = (ROOT / "local.properties").read_text(encoding="utf-8")
    found = re.search(r"^tmdb\.key=(\S+)", text, re.M)
    if not found:
        sys.exit("local.properties has no tmdb.key")
    return found.group(1)


_local = threading.local()


def get(path, params, api_key):
    """GET with retries over one kept-alive connection per thread; returns parsed JSON or None for 404.

    New TLS connections to TMDB are often reset on this network (WinError 10054); a reused connection is not,
    so a connection is opened again only after it fails. The URL with the key is never printed."""
    target = "/3" + path + "?" + urllib.parse.urlencode({**params, "api_key": api_key})
    for attempt in range(8):
        try:
            if getattr(_local, "conn", None) is None:
                _local.conn = http.client.HTTPSConnection("api.themoviedb.org", timeout=15)
            _local.conn.request("GET", target, headers={"User-Agent": "kadr-study-app", "Accept": "application/json"})
            response = _local.conn.getresponse()
            body = response.read()
            if response.status == 404:
                return None
            if response.status == 200:
                return json.loads(body)
            if response.status != 429 and response.status < 500:
                raise RuntimeError(f"{path}: HTTP {response.status}")
            time.sleep(float(response.getheader("Retry-After") or 2 ** min(attempt, 4)))
        except (OSError, http.client.HTTPException):
            _local.conn = None
            time.sleep(0.5 * (attempt + 1))
    raise RuntimeError(f"{path}: gave up after retries")


def lookup(movie_id, tmdb_id, imdb_id, api_key):
    """Returns {source, tmdb, poster, backdrop}; source says how the film was matched."""
    imdb = f"tt{imdb_id}"
    if tmdb_id:
        movie = get(f"/movie/{tmdb_id}", {"language": "ru-RU"}, api_key)
        if movie and movie.get("imdb_id") == imdb:
            return {"source": "movie", "tmdb": tmdb_id, "poster": movie.get("poster_path"), "backdrop": movie.get("backdrop_path")}
    found = get(f"/find/{imdb}", {"external_source": "imdb_id", "language": "ru-RU"}, api_key) or {}
    for kind in ("movie_results", "tv_results"):
        if found.get(kind):
            hit = found[kind][0]
            return {"source": "find-" + kind.split("_")[0], "tmdb": hit.get("id"), "poster": hit.get("poster_path"), "backdrop": hit.get("backdrop_path")}
    return {"source": "none", "tmdb": None, "poster": None, "backdrop": None}


def cached(movie_id, tmdb_id, imdb_id, api_key):
    file = CACHE / f"{movie_id}.json"
    if file.exists():
        return json.loads(file.read_text(encoding="utf-8"))
    if OFFLINE:
        raise RuntimeError(f"film {movie_id} is not cached and --offline is set")
    result = lookup(movie_id, tmdb_id, imdb_id, api_key)
    file.write_text(json.dumps(result), encoding="utf-8")
    return result


def short(path):
    """'/abc.jpg' -> 'abc'; anything unexpected is dropped rather than shipped."""
    match = PATH.match(path or "")
    return match.group(1) if match else ""


def catalogue():
    """Film ids of the shipped catalogue: the MovieLens package that pack-content.mjs reads, checksum verified."""
    envelope = json.loads(PACKAGE.read_text(encoding="utf-8"))
    if hashlib.sha256(envelope["payload"].encode("utf-8")).hexdigest() != envelope["sha256"]:
        sys.exit("MovieLens package checksum mismatch")
    return sorted(int(movie[0]) for movie in json.loads(envelope["payload"])["movies"])


def main():
    CACHE.mkdir(parents=True, exist_ok=True)
    films = catalogue()
    links = {int(row["movieId"]): row for row in csv.DictReader(LINKS.open(encoding="utf-8"))}
    api_key = None if OFFLINE else key()
    started = time.time()
    done = 0

    def one(movie_id):
        nonlocal done
        row = links[movie_id]
        tmdb_id = int(row["tmdbId"]) if row["tmdbId"] else None
        result = cached(movie_id, tmdb_id, row["imdbId"], api_key)
        done += 1
        if done % 500 == 0:
            print(f"{done}/{len(films)} in {time.time() - started:.0f} s", flush=True)
        return movie_id, result

    with ThreadPoolExecutor(max_workers=6) as pool:
        results = dict(pool.map(one, films))

    lines = []
    for movie_id in films:
        poster, backdrop = short(results[movie_id]["poster"]), short(results[movie_id]["backdrop"])
        if poster or backdrop:
            lines.append(f"{movie_id}\t{poster}\t{backdrop}")
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    sources = {}
    for result in results.values():
        sources[result["source"]] = sources.get(result["source"], 0) + 1
    print(f"films {len(films)}, with poster {sum(1 for r in results.values() if short(r['poster']))}, "
          f"with backdrop {sum(1 for r in results.values() if short(r['backdrop']))}, matched by {sources}")
    print(f"wrote {OUT.relative_to(ROOT)}: {OUT.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
