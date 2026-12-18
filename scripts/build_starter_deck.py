#!/usr/bin/env python3
"""Builds app/src/main/assets/starter_deck.json from content/decks/*.json.

Usage: python3 -I scripts/build_starter_deck.py [--check]

Each content file is one deck: {"deck": {"id", "name"}, "words": [...]}. The same word may sit in
several deck files; those entries become one word listing every deck, because the app's seeder
would otherwise treat the second copy as an exact duplicate and drop its deck membership.

The text rules mirror pl.fiszki.core.duplicates.TextNormalizer; the build fails if a word key would
not match what the app computes, so keep the two in sync.

--check exits non-zero when the asset on disk differs from what the content would produce.
"""

import json
import re
import sys
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CONTENT = ROOT / "content" / "decks"
ASSET = ROOT / "app" / "src" / "main" / "assets" / "starter_deck.json"
VERSION = 4

# Display order of the decks in the app; files not listed here come after, by file name.
DECK_ORDER = [
    "verbes", "travail", "maison", "cuisine", "ville", "voyages",
    "sante", "emotions", "societe", "nature", "connecteurs",
]

KINDS = {"NOUN", "VERB", "ADJ", "PHRASE", "OTHER"}
GENDERS = {"M", "F", "N"}

APOSTROPHES = "\u2019\u2018\u02bc\u00b4`"
# java.util.regex \s without UNICODE_CHARACTER_CLASS is ASCII only; \p{Z} adds the Unicode spaces.
ASCII_SPACE = " \t\n\x0b\f\r"
SPECIAL_FOLDS = {
    "ł": "l", "Ł": "L", "đ": "d", "Đ": "D", "ø": "o", "Ø": "O",
    "œ": "oe", "Œ": "OE", "æ": "ae", "Æ": "AE", "ß": "ss",
}
FRENCH_ARTICLES = ["les ", "le ", "la ", "une ", "un ", "l'"]
FRENCH_REFLEXIVES = ["se ", "s'"]


def _is_space(c):
    return c in ASCII_SPACE or unicodedata.category(c).startswith("Z")


def _is_letter_or_digit(c):
    cat = unicodedata.category(c)
    return cat.startswith("L") or cat == "Nd"


def normalize(text):
    if not text:
        return ""
    s = unicodedata.normalize("NFC", text).lower()
    for c in APOSTROPHES:
        s = s.replace(c, "'")
    out, in_space = [], False
    for c in s:
        if _is_space(c):
            if not in_space:
                out.append(" ")
            in_space = True
        else:
            out.append(c)
            in_space = False
    s = "".join(out)
    start, end = 0, len(s)
    while start < end and not _is_letter_or_digit(s[start]):
        start += 1
    while end > start and not _is_letter_or_digit(s[end - 1]):
        end -= 1
    return s[start:end]


def strip_diacritics(text):
    unfolded = "".join(SPECIAL_FOLDS.get(c, c) for c in text)
    decomposed = unicodedata.normalize("NFD", unfolded)
    return unicodedata.normalize("NFC", "".join(c for c in decomposed if unicodedata.category(c) != "Mn"))


def folded_key(text):
    return strip_diacritics(normalize(text))


def _drop_prefix(s, prefixes):
    for p in prefixes:
        if len(s) > len(p) and s.startswith(p):
            return s[len(p):].lstrip()
    return s


def french_meaning_key(text):
    return _drop_prefix(_drop_prefix(normalize(text), FRENCH_ARTICLES), FRENCH_REFLEXIVES)


def french_meaning_keys(text):
    whole = french_meaning_key(text)
    if not whole:
        return set()
    parts = re.split(r"[,;/]", re.sub(r"\([^)]*\)|\[[^\]]*\]", " ", text))
    return {whole} | {k for k in map(french_meaning_key, parts) if k}


def french_typography(text):
    """No-break spaces where French puts a space next to punctuation, so ? ! ; : » never start a line."""
    if not text:
        return text
    text = re.sub(r" +([?!;])", "\u202f\\1", text)
    text = re.sub(r" +:", "\u00a0:", text)
    text = re.sub(r"« +", "«\u00a0", text)
    return re.sub(r" +»", "\u00a0»", text)


def forms(word):
    return [f for f in (normalize(word["pl"]), normalize(word.get("plPerfective") or "")) if f]


def load_decks():
    files = sorted(CONTENT.glob("*.json"))
    if not files:
        sys.exit(f"no deck files in {CONTENT}")
    rank = {d: i for i, d in enumerate(DECK_ORDER)}
    loaded = []
    for f in files:
        data = json.loads(f.read_text(encoding="utf-8"))
        deck = data["deck"]
        loaded.append((deck, data["words"], f.name))
    loaded.sort(key=lambda t: (rank.get(t[0]["id"], len(rank)), t[2]))
    ids = [d["id"] for d, _, _ in loaded]
    if len(set(ids)) != len(ids):
        sys.exit(f"duplicate deck ids: {ids}")
    return loaded


def validate(word, where):
    errors = []
    for field in ("pl", "fr"):
        if not (word.get(field) or "").strip():
            errors.append(f"blank {field}")
    kind = word.get("kind")
    if kind not in KINDS:
        errors.append(f"bad kind {kind!r}")
    gender = word.get("gender")
    if gender is not None and gender not in GENDERS:
        errors.append(f"bad gender {gender!r}")
    if kind == "NOUN" and gender is None:
        errors.append("noun without gender")
    if kind != "NOUN" and gender is not None:
        errors.append("gender on a non-noun")
    if kind != "VERB" and word.get("plPerfective"):
        errors.append("plPerfective on a non-verb")
    if errors:
        sys.exit(f"{where} {word.get('pl')!r}: {', '.join(errors)}")


def merge_entries(entries):
    """One word from the copies of it found in several decks: the fullest French meaning wins."""
    winner = max(entries, key=lambda e: len(e["word"]["fr"]))
    word = dict(winner["word"])
    for e in entries:
        for field in ("plPerfective", "examplePl", "exampleFr", "note"):
            if not word.get(field) and e["word"].get(field):
                word[field] = e["word"][field]
    decks = []
    for e in entries:
        if e["deck"] not in decks:
            decks.append(e["deck"])
    return word, decks


def build():
    loaded = load_decks()
    entries = []
    for deck, words, fname in loaded:
        for w in words:
            validate(w, fname)
            entries.append({"deck": deck["id"], "word": w, "file": fname})

    # Exact duplicates use the app's rule: any aspect form of one word equals any form of the other.
    groups, owner = [], {}
    for e in entries:
        hits = {owner[f] for f in forms(e["word"]) if f in owner}
        if hits:
            target = min(hits)
            for other in sorted(hits - {target}):
                groups[target].extend(groups[other])
                for x in groups[other]:
                    for f in forms(x["word"]):
                        owner[f] = target
                groups[other] = []
            groups[target].append(e)
        else:
            target = len(groups)
            groups.append([e])
        for f in forms(e["word"]):
            owner[f] = target

    out_words, cross_deck = [], []
    for g in groups:
        if not g:
            continue
        word, decks = merge_entries(g)
        if len(g) > 1:
            cross_deck.append((word["pl"], decks, sorted({e["word"]["fr"] for e in g})))
        out_words.append({
            "key": normalize(word["pl"]),
            "pl": word["pl"],
            "fr": french_typography(word["fr"]),
            "kind": word["kind"],
            "gender": word.get("gender"),
            "plPerfective": word.get("plPerfective") or None,
            "examplePl": word.get("examplePl"),
            "exampleFr": french_typography(word.get("exampleFr")),
            "note": french_typography(word.get("note")) or None,
            "decks": decks,
        })

    keys = [w["key"] for w in out_words]
    if len(set(keys)) != len(keys):
        sys.exit("duplicate keys after merging")

    near = []
    for i, a in enumerate(out_words):
        fa = {folded_key(f) for f in forms(a)}
        ma = french_meaning_keys(a["fr"])
        for b in out_words[i + 1:]:
            reasons = []
            if fa & {folded_key(f) for f in forms(b)}:
                reasons.append("same Polish without diacritics")
            if ma & french_meaning_keys(b["fr"]):
                reasons.append("same French meaning")
            if reasons:
                near.append((a["pl"], b["pl"], a["fr"], " and ".join(reasons)))

    asset = {
        "version": VERSION,
        "decks": [{"id": d["id"], "name": d["name"]} for d, _, _ in loaded],
        "words": out_words,
    }
    return asset, loaded, entries, cross_deck, near


def main():
    check = "--check" in sys.argv[1:]
    asset, loaded, entries, cross_deck, near = build()
    text = json.dumps(asset, ensure_ascii=False, indent=1) + "\n"

    words = asset["words"]
    verbs = [w for w in words if w["kind"] == "VERB"]
    pairs = [w for w in verbs if w["plPerfective"]]
    print(f"decks: {len(asset['decks'])}, entries read: {len(entries)}, words: {len(words)}")
    print(f"verbs: {len(verbs)} ({len(pairs)} aspect pairs), "
          + ", ".join(f"{k}: {sum(1 for w in words if w['kind'] == k)}" for k in sorted(KINDS)))
    for d, _, _ in loaded:
        print(f"  {d['id']:<12} {sum(1 for w in words if d['id'] in w['decks']):>3}  {d['name']}")
    print(f"words in several decks: {len(cross_deck)}")
    for pl, decks, frs in cross_deck:
        print(f"  {pl}: {', '.join(decks)}" + (f"  (French variants: {' | '.join(frs)})" if len(frs) > 1 else ""))
    print(f"near duplicates: {len(near)}")
    for a, b, fr, why in near:
        print(f"  {a} ~ {b} ({why}: {fr})")

    if check:
        current = ASSET.read_text(encoding="utf-8") if ASSET.exists() else ""
        if current != text:
            sys.exit(f"{ASSET} is out of date; run scripts/build_starter_deck.py")
        print("asset is up to date")
        return
    ASSET.write_text(text, encoding="utf-8")
    print(f"wrote {ASSET.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
