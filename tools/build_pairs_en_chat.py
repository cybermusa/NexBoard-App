#!/usr/bin/env python3
"""
Builds app/src/main/assets/pairs_en.txt (next words) from everyday speech instead of Wikipedia,
which suggested "a commune" and "a municipality" in a chat.

Sources (downloaded into tools/data/, which git ignores):
  1. OpenSubtitles 2018 English sentences from OPUS (https://www.opensubtitles.org), first part
  2. Tatoeba English sentences (https://tatoeba.org, CC BY 2.0 FR)

Run:  python tools/build_pairs_en_chat.py
"""
import bz2
import collections
import datetime
import gzip
import os
import urllib.request

from build_wordlists import ASSETS, DATA, PAIR_MIN, PAIR_NEXT, keep_en, normalize, sentences_words

SUBTITLES = "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/en.txt.gz"
TATOEBA = "https://downloads.tatoeba.org/exports/per_language/eng/eng_sentences.tsv.bz2"
SUBTITLE_LINES = 25_000_000
PAIR_WORDS_EN = 40_000
# Tatoeba's two stock names would be suggested everywhere.
SKIP_NAMES = {"tom", "mary", "tom's", "mary's"}
# Never offered as a next word (typing them still works).
NOT_OFFERED = {
    "fuck", "fucking", "fucked", "shit", "bitch", "ass", "asshole", "bastard", "damn", "dick", "pussy",
    "cunt", "whore", "slut", "nigger", "faggot", "cock", "motherfucker", "goddamn", "piss", "tits", "rape",
}


def lines():
    """Sentences, a line each: subtitles first, then Tatoeba."""
    print("subtitles", flush=True)
    with urllib.request.urlopen(SUBTITLES) as web, gzip.GzipFile(fileobj=web) as f:
        for i, line in enumerate(f):
            if i >= SUBTITLE_LINES:
                break
            yield line.decode("utf-8", "replace")
    print("tatoeba", flush=True)
    os.makedirs(DATA, exist_ok=True)
    path = os.path.join(DATA, "eng_sentences.tsv.bz2")
    urllib.request.urlretrieve(TATOEBA, path)
    with bz2.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            yield line.rstrip("\n").split("\t")[-1]


def main():
    words = []  # spellings, best first
    with open(os.path.join(ASSETS, "words_en.txt"), encoding="utf-8") as f:
        words = [line.strip() for line in f if line.strip() and not line.startswith("#")]
    spelling = {}
    for w in words:
        spelling.setdefault(w.lower(), w)
    top = [w.lower() for w in words[:PAIR_WORDS_EN]]
    allowed = set(top) - NOT_OFFERED - SKIP_NAMES

    pairs = collections.defaultdict(collections.Counter)
    count = 0
    for line in lines():
        count += 1
        for chain in sentences_words(line):
            keys = [normalize(w).lower() for w in chain]
            for a, b in zip(keys, keys[1:]):
                if a in allowed and b in allowed and a != b and keep_en(a) and keep_en(b):
                    pairs[a][b] += 1
    print(f"{count} sentences", flush=True)

    out = os.path.join(ASSETS, "pairs_en.txt")
    written = 0
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# Built {datetime.date.today()} by tools/build_pairs_en_chat.py from OpenSubtitles 2018 (OPUS) "
                "and Tatoeba (CC BY 2.0 FR). Most frequent first.\n")
        for key in top:
            nxt = [spelling[w] for w, n in pairs.get(key, collections.Counter()).most_common(PAIR_NEXT) if n >= PAIR_MIN]
            if nxt:
                f.write(f"{spelling[key]}\t{' '.join(nxt)}\n")
                written += 1
    print(f"{written} lines, {os.path.getsize(out)} bytes")


if __name__ == "__main__":
    main()
