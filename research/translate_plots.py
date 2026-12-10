"""Machine translation of the English plots into Russian, offline, with Helsinki-NLP/opus-mt-tc-big-en-zle (MarianMT,
CC BY 4.0) converted to CTranslate2 int8. Needs torch, transformers, sentencepiece and ctranslate2, which the rest of
research/ does not: keep them in a separate venv.

    <venv>/Scripts/ct2-transformers-converter --model Helsinki-NLP/opus-mt-tc-big-en-zle --output_dir <ct2> --quantization int8
    <venv>/Scripts/python.exe research/translate_plots.py --model <ct2> [--dir app/src/main/assets]

opus-mt-en-ru was tried first: 4x faster under torch but noticeably worse («богатые Винсент Тауэрс решили»).

Reads the "en" lines of <dir>/film-plots/*.tsv, translates each sentence not yet in research/local/translations-en-ru.json
(sentence splitting is build_content.sentences, so build_content.py applies the same table later without torch), saves
the table and rewrites those lines as "mt". The translation of a CC BY-SA text stays CC BY-SA; the app names the source.
"""
import argparse
import json
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from build_content import ASSETS, TRANSLATIONS, load_translations, sentences, translated  # noqa: E402

MODEL = "Helsinki-NLP/opus-mt-tc-big-en-zle"  # English -> East Slavic; the target language is a token
TARGET = ">>rus<< "


def english_plots(folder):
    """{(file, id): text} of the English plots, paragraph breaks restored."""
    out = {}
    for file in sorted(folder.glob("*.tsv")):
        for line in file.read_text(encoding="utf-8").splitlines():
            movie, language, text = line.split("\t", 2)
            if language == "en":
                out[(file, movie)] = text.replace("\\n", "\n")
    return out


def translate(missing, model_dir, batch):
    """{sentence: Russian} through the CTranslate2 int8 conversion of MODEL (about 25 times faster than torch on CPU)."""
    import ctranslate2
    from transformers import AutoTokenizer
    tokenizer = AutoTokenizer.from_pretrained(MODEL)
    translator = ctranslate2.Translator(model_dir, device="cpu", inter_threads=3, intra_threads=4)
    # Similar lengths in one batch waste less padding.
    order = sorted(missing, key=len)
    out, started = {}, time.perf_counter()
    for start in range(0, len(order), 1024):
        chunk = order[start:start + 1024]
        tokens = [tokenizer.convert_ids_to_tokens(tokenizer.encode(TARGET + s)) for s in chunk]
        results = translator.translate_batch(tokens, beam_size=4, max_batch_size=batch, max_decoding_length=400)
        for source, result in zip(chunk, results):
            ids = tokenizer.convert_tokens_to_ids(result.hypotheses[0])
            out[source] = tokenizer.decode(ids, skip_special_tokens=True).strip()
        done = start + len(chunk)
        print(f"{done}/{len(order)} sentences, {done / (time.perf_counter() - started):.1f}/s", flush=True)
    return out


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dir", default=str(ASSETS))
    parser.add_argument("--model", required=True, help="folder of the CTranslate2 conversion of MODEL")
    parser.add_argument("--batch", type=int, default=32)
    args = parser.parse_args()
    folder = Path(args.dir) / "film-plots"
    plots = english_plots(folder)
    table = load_translations()
    missing = sorted({s for text in plots.values() for p in text.split("\n") for s in sentences(p)} - table.keys())
    print(len(plots), "English plots,", len(missing), "sentences to translate", flush=True)
    if missing:
        table.update(translate(missing, args.model, args.batch))
        TRANSLATIONS.write_text(json.dumps({"model": MODEL, "sentences": dict(sorted(table.items()))}, ensure_ascii=False,
                                           indent=0), encoding="utf-8")
    changed = {}
    for (file, movie), text in plots.items():
        russian = translated(text, table)
        if russian:
            changed.setdefault(file, {})[movie] = russian
    for file, rows in changed.items():
        lines = []
        for line in file.read_text(encoding="utf-8").splitlines():
            movie, language, text = line.split("\t", 2)
            if movie in rows:
                line = f"{movie}\tmt\t" + rows[movie].replace("\t", " ").replace("\n", "\\n")
            lines.append(line)
        file.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
    print("translated plots", sum(len(r) for r in changed.values()), flush=True)


if __name__ == "__main__":
    main()
