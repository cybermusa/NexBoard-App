#!/usr/bin/env python3
"""
Builds NexBoard's built-in word lists and next-word lists (spec D4 / D5):

    app/src/main/assets/words_bn.txt   top 100,000 Bangla words, best first
    app/src/main/assets/words_en.txt   top  50,000 English words, best first
    app/src/main/assets/pairs_bn.txt   word<TAB>next1 ... next6, for the top 20,000 words
    app/src/main/assets/pairs_en.txt

Sources (downloaded into tools/data/, which git ignores; never put them in the APK):
  1. hermitdave/FrequencyWords, OpenSubtitles 2018 word counts (CC BY-SA 4.0)
  2. Wikipedia 20231101 text, Hugging Face dataset wikimedia/wikipedia, folders
     20231101.bn and 20231101.simple (CC BY-SA 3.0 / GFDL)

Run on the PC:  pip install pyarrow huggingface_hub
                python tools/build_wordlists.py            (both languages)
                python tools/build_wordlists.py bn         (one language)

The word rules match the app (suggest/WordText.kt, suggest/TextLearner.kt, suggest/BanglaText.kt).
"""
import collections
import datetime
import os
import re
import sys
import unicodedata
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA = os.path.join(ROOT, "tools", "data")
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")

SUBTITLES = "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/{lang}/{lang}_full.txt"
WIKI_FOLDER = {"bn": "20231101.bn", "en": "20231101.simple"}
WORDS_KEEP = {"bn": 100_000, "en": 50_000}
PAIR_WORDS = 20_000
PAIR_NEXT = 6
PAIR_MIN = 3

ZWNJ, ZWJ = "\u200c", "\u200d"


# ---------------------------------------------------------------- word rules (same as the app)

def normalize(word: str) -> str:
    """BanglaText.normalize: NFC, one apostrophe form."""
    return unicodedata.normalize("NFC", word).replace("\u2019", "'").replace("\u2018", "'")


def is_word_char(c: str) -> bool:
    """WordText.isWordChar: letters, combining marks, ZWJ, ZWNJ."""
    if c == ZWNJ or c == ZWJ:
        return True
    cat = unicodedata.category(c)
    return cat.startswith("L") or cat in ("Mn", "Mc", "Me")


GLUE = set("@/_#:\\")


def glue(text: str, i: int) -> bool:
    """TextLearner.glue: a digit, @ / _ # : \\ or a dot inside a token touches the word."""
    c = text[i]
    if c.isdigit() or c in GLUE:
        return True
    if c == ".":
        before = i > 0 and not text[i - 1].isspace()
        after = i + 1 < len(text) and not text[i + 1].isspace() and text[i + 1] != "."
        return before and after
    return False


def sentences_words(text: str):
    """
    Yields lists of words, one list per run of words joined only by spaces (a sentence part).
    Same as TextLearner.extract: a glued word is dropped and breaks the chain; any character
    other than a space breaks the chain.
    """
    n = len(text)
    i = 0
    chain = []
    while i < n:
        c = text[i]
        if is_word_char(c) and c != ZWNJ and c != ZWJ:
            start = i
            while i < n and (is_word_char(text[i]) or (
                    text[i] in "'\u2019" and i > 0 and i + 1 < n and text[i - 1].isalpha() and text[i + 1].isalpha())):
                i += 1
            word = text[start:i]
            if (start > 0 and glue(text, start - 1)) or (i < n and glue(text, i)):
                if chain:
                    yield chain
                chain = []
            else:
                chain.append(word)
            continue
        if c not in " \t\u00a0":
            if chain:
                yield chain
            chain = []
        i += 1
    if chain:
        yield chain


BN_LETTER_START = re.compile(r"^[\u0985-\u09B9\u09CE\u09DC-\u09DF\u09F0\u09F1]")


def keep_bn(word: str) -> bool:
    if not 1 <= len(word) <= 30:
        return False
    for c in word:
        o = ord(c)
        if c in (ZWJ, ZWNJ):
            continue
        if not 0x0980 <= o <= 0x09FF or 0x09E6 <= o <= 0x09EF or c in "\u0964\u0965":
            return False
    return bool(BN_LETTER_START.match(word))


EN_WORD = re.compile(r"^[A-Za-z]+(?:'[A-Za-z]+)*$")


def keep_en(word: str) -> bool:
    return 1 <= len(word) <= 30 and bool(EN_WORD.match(word))


def key_of(word: str, lang: str) -> str:
    """BanglaText.key: lower case, no ZWJ / ZWNJ."""
    k = word.replace(ZWJ, "").replace(ZWNJ, "")
    return k.lower() if lang == "en" else k


# ---------------------------------------------------------------- downloads

def download(url: str, path: str):
    if os.path.exists(path) and os.path.getsize(path) > 0:
        print(f"  have {os.path.relpath(path, ROOT)}")
        return
    print(f"  downloading {url}")
    tmp = path + ".part"
    urllib.request.urlretrieve(url, tmp)
    os.replace(tmp, path)


def wiki_files(lang: str):
    from huggingface_hub import hf_hub_download, list_repo_files
    folder = WIKI_FOLDER[lang]
    names = [f for f in list_repo_files("wikimedia/wikipedia", repo_type="dataset")
             if f.startswith(folder + "/") and f.endswith(".parquet")]
    paths = []
    for name in sorted(names):
        print(f"  wikipedia {name}")
        paths.append(hf_hub_download("wikimedia/wikipedia", name, repo_type="dataset", local_dir=DATA))
    return paths


def wiki_texts(paths):
    import pyarrow.parquet as pq
    for p in paths:
        f = pq.ParquetFile(p)
        for batch in f.iter_batches(batch_size=2000, columns=["text"]):
            for t in batch.column(0).to_pylist():
                if t:
                    yield t


# ---------------------------------------------------------------- build

def build(lang: str):
    print(f"[{lang}]")
    os.makedirs(DATA, exist_ok=True)
    keep = keep_bn if lang == "bn" else keep_en

    # 1. Subtitles counts.
    sub_path = os.path.join(DATA, f"{lang}_full.txt")
    download(SUBTITLES.format(lang=lang), sub_path)
    sub = collections.Counter()
    # key -> spelling -> count. The subtitles file is all lower case, so for English the
    # Wikipedia spelling (not at the start of a sentence part) wins: "I", "Monday".
    spelling = collections.defaultdict(collections.Counter)
    wiki_spelling = collections.defaultdict(collections.Counter)
    with open(sub_path, encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").rsplit(" ", 1)
            if len(parts) != 2 or not parts[1].isdigit():
                continue
            w = normalize(parts[0].strip())
            if not keep(w):
                continue
            k = key_of(w, lang)
            sub[k] += int(parts[1])
            spelling[k][w] += int(parts[1])
    print(f"  subtitles: {len(sub)} words, {sum(sub.values())} tokens")

    # 2. Wikipedia counts and pairs.
    wiki = collections.Counter()
    pairs = collections.defaultdict(collections.Counter)
    try:
        paths = wiki_files(lang)
    except Exception as e:  # noqa: BLE001
        print(f"  Wikipedia download failed: {e}")
        print("  Download the parquet files of wikimedia/wikipedia folder "
              f"{WIKI_FOLDER[lang]} from https://huggingface.co/datasets/wikimedia/wikipedia "
              f"into {DATA}/{WIKI_FOLDER[lang]}/ and run again.")
        paths = []
    docs = 0
    for text in wiki_texts(paths):
        docs += 1
        for chain in sentences_words(text):
            prev = None
            prev_ok = False   # English: the previous word may start a pair
            before_cap = False  # English: the word before the previous one had a capital
            for pos, w in enumerate(chain):
                w = normalize(w)
                if not keep(w):
                    prev = None
                    continue
                k = key_of(w, lang)
                wiki[k] += 1
                if pos > 0:
                    wiki_spelling[k][w] += 1
                if lang == "en":
                    # Wikipedia titles and names make poor chat pairs: a capitalised word inside a
                    # sentence (other than "I") neither starts nor ends a pair, and "I" after a
                    # capitalised word is a number ("World War I"), not the pronoun.
                    cap = w[0].isupper() and pos > 0
                    ok = not before_cap if w == "I" else not cap
                    # One-letter words other than "a" and "I" are letters (U-boat, type B).
                    if len(k) == 1 and k not in ("a", "i"):
                        ok = False
                    if prev is not None and prev_ok and ok:
                        pairs[prev][k] += 1
                    # Even at the start of a sentence part: "(Elizabeth I of …".
                    before_cap = w[0].isupper() and w != "I"
                    prev_ok = ok
                elif prev is not None:
                    pairs[prev][k] += 1
                prev = k
        if docs % 20000 == 0:
            print(f"  wikipedia: {docs} articles, {len(wiki)} words")
    print(f"  wikipedia: {docs} articles, {len(wiki)} words, {sum(wiki.values())} tokens")

    # 3. Scores: per million in each source, half and half.
    sub_total = max(1, sum(sub.values()))
    wiki_total = max(1, sum(wiki.values()))
    score = {}
    for k in set(sub) | set(wiki):
        if sub[k] >= 3 or wiki[k] >= 5:
            score[k] = 0.5 * sub[k] * 1e6 / sub_total + 0.5 * wiki[k] * 1e6 / wiki_total
    ranked = sorted(score, key=lambda k: -score[k])[:WORDS_KEEP[lang]]

    # 4. Every word of the current list stays (appended at the end when it fell out).
    words_path = os.path.join(ASSETS, f"words_{lang}.txt")
    have = set(ranked)
    old = []
    if os.path.exists(words_path):
        with open(words_path, encoding="utf-8") as f:
            for line in f:
                w = normalize(line.strip())
                if w and not w.startswith("#"):
                    old.append(w)
    for w in old:
        k = key_of(w, lang)
        if k not in have:
            have.add(k)
            ranked.append(k)
        if w != k:
            spelling[k][w] += 1_000_000  # the current list's capitals ("I") stay

    def shown(k):
        if lang == "en":
            # Lower case unless Wikipedia nearly always writes it with a capital inside a
            # sentence ("I", "Monday", "English"); titles make words like "Love" look capitalised.
            s = wiki_spelling.get(k)
            if s:
                total = sum(s.values())
                if s.get(k, 0) < 0.1 * total:
                    return max((w for w in s if w != k), key=lambda w: s[w])
                return k
        s = spelling.get(k)
        return s.most_common(1)[0][0] if s else k

    stamp = datetime.date.today().isoformat()
    header = (f"# Built {stamp} by tools/build_wordlists.py from hermitdave/FrequencyWords "
              "(OpenSubtitles 2018, CC BY-SA 4.0) and Wikipedia 20231101 (CC BY-SA 3.0). Most frequent first.\n")
    with open(words_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(header)
        for k in ranked:
            f.write(shown(k) + "\n")
    print(f"  wrote {os.path.relpath(words_path, ROOT)}: {len(ranked)} words, "
          f"{os.path.getsize(words_path) / 1e6:.1f} MB")

    # 5. Pairs for the top words. English ones come from everyday speech: build_pairs_en_chat.py.
    if lang == "en":
        return
    in_list = set(ranked)
    pairs_path = os.path.join(ASSETS, f"pairs_{lang}.txt")
    lines = 0
    with open(pairs_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(header)
        for k in ranked[:PAIR_WORDS]:
            nxt = [n for n, c in pairs.get(k, {}).items() if c >= PAIR_MIN and n in in_list]
            if not nxt:
                continue
            nxt.sort(key=lambda n: -pairs[k][n])
            f.write(shown(k) + "\t" + " ".join(shown(n) for n in nxt[:PAIR_NEXT]) + "\n")
            lines += 1
    print(f"  wrote {os.path.relpath(pairs_path, ROOT)}: {lines} words with next words, "
          f"{os.path.getsize(pairs_path) / 1e6:.1f} MB")


if __name__ == "__main__":
    for lang in (sys.argv[1:] or ["bn", "en"]):
        build(lang)
