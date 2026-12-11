"""Cut the app fonts from the Google Fonts variable files: static weights, Latin + Cyrillic subset.

    py -3 research/design/subset_fonts.py <folder with Onest[wght].ttf>

Sources (SIL Open Font License 1.1): github.com/google/fonts, ofl/onest/Onest[wght].ttf
. Output: app/src/main/res/font/{onest_regular,onest_semibold,onest_bold}.ttf
(Literata was dropped in 0.8 for an iOS-like grotesque heading, research/experiments/2026-12-12-ios-style.md).
Glyphs outside the subset (Latin Extended, e.g. «ł», «ő» in original titles) come from the system fallback font.
Needs fonttools. Sizes are measured in research/experiments/2026-12-11-font-weight.md.
"""
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "app/src/main/res/font"
UNICODES = ("U+0020-007E,U+00A0-00FF,U+0401,U+0410-044F,U+0451,U+2010-2026,U+00AB,U+00BB,"
            "U+2116,U+20BD,U+2190-2193,U+2212,U+2605,U+2606,U+2713,U+00D7")
FONTS = [("Onest[wght].ttf", {"wght": 400}, "onest_regular.ttf"),
         ("Onest[wght].ttf", {"wght": 600}, "onest_semibold.ttf"),
         ("Onest[wght].ttf", {"wght": 700}, "onest_bold.ttf")]


def cut(source: Path, location: dict, target: Path):
    font = instancer.instantiateVariableFont(TTFont(source), location)
    options = subset.Options()
    options.layout_features = ["kern", "liga", "calt", "locl", "tnum", "lnum"]
    options.name_IDs = ["*"]
    subsetter = subset.Subsetter(options)
    subsetter.populate(unicodes=subset.parse_unicodes(UNICODES))
    subsetter.subset(font)
    font.save(target)
    print(f"{target.name}: {target.stat().st_size // 1024} KB")


def main():
    folder = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
    OUT.mkdir(parents=True, exist_ok=True)
    for source, location, name in FONTS:
        cut(folder / source, location, OUT / name)


if __name__ == "__main__":
    main()
