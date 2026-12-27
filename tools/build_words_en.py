#!/usr/bin/env python3
"""
Adds the words people write today to app/src/main/assets/words_en.txt. The first list came from
2018 film subtitles and Simple English Wikipedia and had no "screenshot", "WhatsApp" or "login".

The frequencies come from the wordfreq package (web, social media, news, subtitles, books; data
CC BY-SA 4.0). A Hunspell English dictionary keeps typing mistakes out, so autocorrect still
fixes them.

Run once on the list built by build_wordlists.py:
    pip install wordfreq spylls
    npm pack dictionary-en && tar xzf dictionary-en-*.tgz -C tools/data
    python tools/build_words_en.py
"""
import datetime
import os
import string

import wordfreq
from spylls.hunspell import Dictionary

from build_wordlists import ASSETS, DATA, keep_en

LOOK_AT = 250_000  # how far down wordfreq to look
KEEP = 20_000  # AutoCorrect.COMMON
# Spelled their own way, or too new for the sources.
EXTRA = ["WhatsApp", "TikTok", "ChatGPT", "Gemini", "Gmail", "YouTube", "iPhone", "Wi-Fi", "screenshot",
         "screenshots", "vlog", "vlogs", "vlogger", "chatbot", "unfollow", "unfriend", "logout", "login",
         "signup", "bKash", "Nagad", "Imo", "voiceover", "thumbnail", "reel", "reels", "shorts"]
NOT_ADDED = {
    "fuck", "fucking", "fucked", "shit", "bitch", "ass", "asshole", "bastard", "dick", "pussy", "cunt",
    "whore", "slut", "nigger", "faggot", "cock", "motherfucker", "goddamn", "tits", "porn", "porno",
    "wtf", "nsfw", "https",
}


def near(word):
    """Words one typing slip away."""
    cuts = [(word[:i], word[i:]) for i in range(len(word) + 1)]
    for a, b in cuts:
        if b:
            yield a + b[1:]
            for c in string.ascii_lowercase:
                if c != b[0]:
                    yield a + c + b[1:]
        if len(b) > 1:
            yield a + b[1] + b[0] + b[2:]
        for c in string.ascii_lowercase:
            yield a + c + b


def main():
    path = os.path.join(ASSETS, "words_en.txt")
    with open(path, encoding="utf-8") as f:
        lines = f.read().splitlines()
    old = [w for w in lines if w and not w.startswith("#")]
    have = {w.lower() for w in old}
    ranked = wordfreq.top_n_list("en", LOOK_AT, wordlist="large")
    rank = {w: i for i, w in enumerate(ranked)}
    hunspell = Dictionary.from_files(os.path.join(DATA, "package", "index"))

    added = {}  # lower case -> (spelling, place)
    for i, w in enumerate(ranked):
        if w in have or w in NOT_ADDED or len(w) < 3 or not keep_en(w) or not w.isascii():
            continue
        # "dont", "youre": autocorrect's business.
        if any(w[:k] + "'" + w[k:] in have for k in range(1, len(w))):
            continue
        z = wordfreq.zipf_frequency(w, "en")
        lower_ok, name_ok = hunspell.lookup(w), hunspell.lookup(w.capitalize())
        if lower_ok or name_ok:
            if z < 1.8:
                continue
        else:
            # Not in the dictionary: only a common one that is not a slip for a far commoner word.
            if z < 3.0 or any(wordfreq.zipf_frequency(n, "en") >= z + 1.5 for n in set(near(w))):
                continue
        added[w] = (w if lower_ok or not name_ok else w.capitalize(), i * 1.3)
    for w in EXTRA:
        key = w.lower()
        if keep_en(w) and key not in have:
            place = added.get(key, (w, rank.get(key, 30_000) * 1.3))[1]
            added[key] = (w, min(place, 30_000))

    # The most common words keep their places: autocorrect only ever writes one of these, and
    # moving them would change what it does to Banglish ("jabo" became "jab").
    everything = [(float(i), w) for i, w in enumerate(old)]
    everything += [(max(KEEP + p / 1_000_000, p), w) for w, p in added.values()]
    everything.sort(key=lambda e: e[0])
    header = [f"# Built {datetime.date.today()} by tools/build_wordlists.py and tools/build_words_en.py from "
              "hermitdave/FrequencyWords (CC BY-SA 4.0), Wikipedia (CC BY-SA 3.0) and wordfreq (CC BY-SA 4.0). "
              "Most frequent first."]
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(header + [w for _, w in everything]) + "\n")
    print(f"{len(old)} words, {len(added)} added, {len(everything)} now")


if __name__ == "__main__":
    main()
