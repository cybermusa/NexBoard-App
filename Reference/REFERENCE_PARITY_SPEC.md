# NexBoard: smooth key preview, accurate taps, better suggestions (v0.7 spec)

Status: written 2026-12-19 from a read of NexBoard v0.6.8 (versionCode 24), updated the same day with the user's answers (see the last section). Updated again on 2026-12-19 (second session): Part F (key positions matched to Likhun) was added and goes first; C1 is dropped. Read `Reference/handoff.md` and `docs/ARCHITECTURE.md` first; this file changes only what it names. Everything else stays as those files say. Two small questions are still open (end of Part F); they do not block F1 or F2.

**Built 2026-12-20:** everything in this file except A5 (not needed so far) and F3 (waits for the user's Likhun screenshots). v0.7.0 = F1 + F2; v0.7.1 = A1, B2, B3, B4 and the tap log file; v0.7.2 = all the rest (Part E, C2, C3, B1, B5–B8, D1–D9, A2, A3) in one build. See the "Order of work" list for the check results.

## How to use this file

- The master copy of this file is `Reference/REFERENCE_PARITY_SPEC.md`. If `docs/REFERENCE_PARITY_SPEC.md` also exists, it is an older copy of the same text: delete it and keep only the one in `Reference/`.
- Each change has an id (A1, B2 …), the NexBoard file and function it touches, the target behaviour, and a check.
- Work in the order of the "Order of work" section. Each step builds and runs on its own.
- After each step: build with `gradlew.bat installDebug`, run `adb shell ime set com.cybermusa.nexboard/.ime.NexBoardImeService`, test on the S25 Ultra, then update `docs/ARCHITECTURE.md` where its notes no longer match.

## Where the numbers come from (licensing, read once)

- The user compared NexBoard with a reference keyboard on the same phone: a Bangla keyboard built on AOSP LatinIME. Its key preview and touch handling are AOSP LatinIME's, unchanged.
- This file holds only behaviour, timings and sizes (facts, not code). No code or asset from any other app is in this file or needed.
- Write NexBoard's own Kotlin. Where a model is useful, use AOSP LatinIME (Apache-2.0): `KeyPreviewChoreographer`, `KeyPreviewDrawParams`, `KeyPreviewView`, `PointerTracker`, `RichInputConnection`.
- Word data comes only from the open sources named in D4 (CC BY-SA). No dictionary from any keyboard app.
- The handoff rule stays: do not decompile or copy code or assets from Ridmik or any other keyboard app.

---

## Part A: key preview, matched to the reference

### A0. Target behaviour (the reference, measured)

The user's reference theme is in the "family A" group (their Nightfall / Basic / Midnight type themes). Build family A only. Family B (the reference's 80 dp previews that scale on both axes) is not needed.

| Property | Reference (family A) | NexBoard v0.6.8 | Same? |
|---|---|---|---|
| Grow on press | scale 0.98 → 1.00 in 17 ms, decelerate (`1-(1-t)^2`) | same | yes |
| Shrink on release | scale 1.00 → 0.94 in 53 ms, accelerate (`t^2`), then gone | same | yes |
| Shrink waits for grow | yes | yes | yes |
| Opacity | 1.0 always, no fade | same | yes |
| Pivot | bottom centre | same | yes |
| Which axis scales | height only | height only | yes |
| When the 17 ms starts | at the first drawn frame (Android animators commit their start time on the first frame) | at the touch event | **no (A1)** |
| Main thread during the 70 ms | only the animation; suggestions run 100 ms after the key, on another thread | suggestions, several blocking text reads, full keyboard redraw | **no (Part B)** |
| Height | 122 dp, fixed | 1.94 key heights (about 94 dp at 80 %) | **no (A2)** |
| Bottom edge | key top + 50 dp | key top + 0.80 key heights | **no (A2)** |
| Width | key width + 8 dp (portrait); 40 dp fixed (landscape) | key width + 15 dp | **no (A2)** |
| Corner radius | 4 dp | 2 dp | **no (A3)** |
| Colour | theme popup colour if set, else `blendARGB(key, #51607A, 0.30)` | `blendARGB(key, popup, 0.25)` | **no (A3)** |
| Label size | 82 % of the key height | same | yes |
| Label position | centred in the box minus a 45 dp band at the bottom (so above the finger) | centred between box top and key top | close (A3) |
| Label too wide | squeezed sideways (text scale X) to fit the box | text size reduced | **no (A3)** |
| Stay time after release | 0 ms | 0 ms default | yes |
| Animator duration scale (developer options) | honoured | honoured (`ValueAnimator.getDurationScale()`) | yes |

### A1. Start the animation clock at the first drawn frame (main smoothness fix)

File: `keyboard/PopupOverlayView.kt`.

Problem: `showPreview` sets `shownAt` to the time the touch was handled. The first frame is drawn up to one frame later (8.3 ms at 120 Hz, 16.7 ms at 60 Hz, more when the main thread is busy). By then much of the 17 ms grow has passed, so the preview often appears already full size. The same happens to the first frames of the shrink (`releaseAt` is the finger-up time). The reference never skips: its animator's clock starts on the first frame it draws.

Change:
1. In `KeyPreview`, use `shownAt = 0L` to mean "not started". `showPreview` sets it to 0 and calls `invalidate()`.
2. In `drawPreviews`, `now` is the frame time (`AnimationUtils.currentAnimationTimeMillis()` inside `onDraw`). If `p.shownAt == 0L`, set `p.shownAt = now`, so the first drawn frame shows scale 0.98.
3. Release: keep the requested time (`releaseAt = request + stayTime`), but start the shrink at the first frame drawn at or after `max(releaseAt, grown)`. Store that frame time as the shrink start, so the first shrink frame shows scale 1.00.
4. Do the same for the space-bar slide box (`SpaceSlide.shownAt` and the settle/shrink starts).
5. Keep pooling, `postInvalidateOnAnimation()` and the "grow before shrink" rule as they are.

Check: Developer options → Animator duration scale 10x. Grow then takes 170 ms and shrink 530 ms. Tap one key on the reference keyboard, then on NexBoard. Both must show the box start slightly short, rise to full height, then sink by 6 % and vanish, at the same pace. Set the scale back to 1x afterwards.

### A2. Size and position

File: `keyboard/KeyboardView.kt`, `showPreview` and the constants `PREVIEW_HEIGHT_KEYS` / `PREVIEW_ABOVE_KEYS`.

- Box height: 122 dp, fixed (not tied to the key height).
- Box bottom: `keyTop + 50 dp` (in overlay coordinates: `r.top + oy + dp(50f)`). Box top: bottom − 122 dp, clamped to ≥ 0.
- Box width: portrait = key draw width + 8 dp; landscape = 40 dp. Centre it on the key; clamp it inside the overlay (as now).
- `textBottom` for the label area: box bottom − 45 dp. The label is centred between the box top and that line.
- Space-bar slide box (`startSlide`): height = 0.6 × the key-preview height (0.6 × 122 dp = 73.2 dp), width = space key width, bottom on the space key's top (as now).

Check: hold `g` on both keyboards and compare screenshots. The box tops must line up within 2 dp and the widths within 2 dp.

### A3. Look

File: `keyboard/PopupOverlayView.kt`, `drawPreviews` / `drawCentered`.

- Corner radius of the key preview and the space slide box: 4 dp (`previewCorner`).
- Colour: `ColorUtils.blendARGB(theme.key, 0xFF51607A.toInt(), 0.30f)`. Add `previewBlend` and `previewBlendRatio` to `KeyboardTheme` so later themes can override them.
- A label wider than the box minus 8 dp is squeezed sideways (`textPaint.textScaleX = maxW / w`), not made smaller. Reset `textScaleX = 1f` before each label.
- Long-press popup: unchanged.

### A4. Keep NexBoard's handling of a repeated key

When the same key is pressed again while its last preview still shrinks, NexBoard removes the old preview at once and grows a new one. Keep this. (In AOSP's model the old shrink can end and hide the new preview early.)

### A5. Optional, only if A1 + Part B are not enough

Draw each preview as its own small child `View` in the overlay and animate `scaleY` with `ViewPropertyAnimator` or `ObjectAnimator`, like AOSP's `KeyPreviewChoreographer`. Then each animation frame changes only a render property and redraws nothing. Pool the views; set them `INVISIBLE`, never `GONE`, when done.

---

## Part B: keep the main thread free while a key animates

On every key, NexBoard's main thread does work that the reference defers or does elsewhere. Any of it can push an animation frame past its deadline, so the 17 ms grow or the 53 ms shrink loses frames.

| Id | Where | Now | Change |
|---|---|---|---|
| B1 | `NexBoardImeService.scheduleRefresh` / `refreshSuggestions` | posted at once after each key; `Suggester.suggest` runs on the main thread | Debounce: `postDelayed(refreshRunnable, 100)` (the reference waits 100 ms). Read the text before the cursor on the main thread, run `Suggester.suggest` on one background thread (single-thread executor), post the result back, and drop it if a newer request started (generation counter). |
| B2 | `KeyFeedback.systemTouchSounds` | with Key sound on "System default" (the default), reads `Settings.System.SOUND_EFFECTS_ENABLED` (a cross-process call) on every key press | Read it in `onStartInputView` and on a `ContentObserver` change; keep it in a field. |
| B3 | `KeyboardView.handleDown` | `onKeyPressFeedback` (vibration, sound) runs before `showPreview` | Call `showPreview` first, then feedback. |
| B4 | `KeyboardView.handleDown` / `handleUp` | always `invalidate()` the whole keyboard | A letter key under its preview looks the same pressed or not. Invalidate only when something visible changes: a non-letter key's pressed colour, shift, delete armed, cursor mode, page or layout. |
| B5 | `KeyboardView.onDraw` | builds `pressedKeys` (filter, map, set) every frame; sets typeface, size, measures text for every key every frame | Cache per key, once per layout / shift / size change: text to draw, typeface, text size, x and y of label and hint, icon bounds. `onDraw` only draws. No allocations in `onDraw`. |
| B6 | `UndoHistory.beforeEdit` → `snapshot` | at the first key of each word, after a 1.5 s pause and on kind changes, `getExtractedText` copies up to 50,000 characters from the app before the key is committed | Take the TYPING / DELETE snapshot while idle instead: 150 ms after the last edit (and after a space or punctuation), store a "ready snapshot" with an edit counter. In `beforeEdit`, use it if no edit or outside selection change happened since; only fall back to the live read when it is stale. Keep the live read for BIG edits (paste, AI, voice, Delete all). Undo results must not change. |
| B7 | `NexBoardImeService.onUpdateSelection` → `updateAutoCaps` | `getCursorCapsMode` (blocking call into the app) on every cursor change while typing English | Keep a cached window of up to 64 characters before the cursor, updated by NexBoard's own commits and deletes. Compute caps from it with `TextUtils.getCapsMode(cache, cache.length, reqModes)` using the field's caps flags. If `onUpdateSelection` reports a position NexBoard did not cause, mark the cache stale and refresh it once, 100 ms later. The same cache serves `currentWordContext()` (no `getTextBeforeCursor(64)` per key). |
| B8 | `NexBoardImeService.deleteBackward` | `getSelectedText` + `getTextBeforeCursor` on every delete and every repeat (50 ms) | Skip `getSelectedText` when `hasSelection` is false (already tracked in `onUpdateSelection`); use the cache from B7 for the text before the cursor. |

Check (all three on the S25 Ultra):
- Developer options → Profile HWUI rendering → "On screen as bars". Type a long sentence fast in WhatsApp: no bar above the horizontal line while typing.
- Paste about 20,000 characters into a notes app, then type at the end: no visible pause at the start of each word.
- Suggestions still appear (about 0.1 s later than now), and Undo still restores whole words.

---

## Part C: tap accuracy

| Id | Where | Now | Change | Why |
|---|---|---|---|---|
| C1 | `KeyboardSettings.longPressMs` | default 230 ms | **Dropped (user, 2026-12-19): the user sets the long-press time in Settings themselves. Keep the 230 ms default and the 100–700 range.** | Background: a tap held just over the long-press time opens the popup with the hint selected, and on Bangla keys that types the shift letter (দ→ধ, ক→খ). Likhun uses 300 ms. |
| C2 | `KeyboardView.handleUp`, `KeyCode.SPACE` | a slide past the touch slop (about 8 dp) that does not switch language types nothing | If the slide does not switch language, the box springs back (as now) and a space is typed, like the reference. | Thumbs drift a few dp on space during fast typing; those spaces are lost today. |
| C3 | `KeyboardView.handleMove` / `handleUp` (space), `isFlick`, `SPACE_SWITCH_DP` | slide box shows past the touch slop; switch at 20 dp, or a flick of 16 dp under 300 ms | Decided by the user: switch only on a long slide. Delete `isFlick` and its use. Switch when `abs(dx) >= max(dp(20f), 0.35f * spaceKeyWidth)` (about 60–70 dp on the S25 Ultra portrait layout; the reference uses 0.8 × space width). Start the slide box (`startSlide`) only when `abs(dx) >= dp(16f)` and `abs(dx) >= abs(dy)`, so small drifts show nothing. Rename `SPACE_SWITCH_DP` to `SPACE_SWITCH_MIN_DP` and add `SPACE_SWITCH_FRACTION = 0.35f`. | A fast thumb tap on space can move 16 dp in under 300 ms, so the flick rule switched language by accident. |
| C4 | `KeyboardView.findKey` / `movedOffKey` | row band + nearest key edge, 8 dp hysteresis | Keep. It matches the reference (gaps belong to the nearest key; 8 dp before a slide changes key). | — |
| C5 | `KeyboardView.handleDown` rolling commit | a new finger commits letter keys held by other fingers | Keep. Same as the reference. | — |
| C6 | Touch thresholds | `deleteSwipeThreshold` 48 dp, touch slop from `ViewConfiguration` | Keep: they are already in dp. Never add raw-pixel thresholds. | The reference uses raw pixels for its space and delete slides, which behave differently on every screen density. |

Debug aid (add, off by default): a developer setting "Log taps" that logs each tap as `x, y, key chosen, key under the down point, down-to-up ms` under logcat tag `NexBoardTaps`. Use it to find which keys get mixed up.

Check: 50 fast taps on space with a slight sideways drift: 50 spaces, no language switch, no slide box flashing. A slow slide across most of the space bar still switches language.

---

## Part D: suggestions and dictionary

The user's three problems, in their order: (1) next words do not come, (2) no help when a letter is mistyped, (3) the order is wrong. Missing words were not named, but D4 also fixes them.

What NexBoard does today (v0.6.8, `suggest/`):
- `WordList` holds `assets/words_bn.txt` / `words_en.txt`: 30,000 words each, from film subtitles (hermitdave/FrequencyWords, OpenSubtitles 2018, CC BY-SA 4.0), most frequent first. Score of a built-in word: `1,000,000 / (rank + 100)`.
- `UserDictionary` learns every finished word (`learnCurrentWord` before space, Enter or punctuation) and every picked suggestion, plus the pair "previous word → word". Score: `+3,000` per time typed, `+20,000` per time the pair was typed.
- Next word (nothing typed after a space) comes only from the user's own learned pairs, and only when "personalized" is on. There are no built-in pairs.

Causes:
- (1) Next words: no built-in pairs. A pair the user has never typed, or anything after "Clear dictionary", gives an empty strip.
- (2) Mistyped letters: `complete()` matches the exact prefix only. One wrong letter (ি for ী, স for শ) and the right word never appears.
- (3) Order: one typed occurrence of any word is worth 3,000, the same as the built-in word ranked about 230. So every word typed once (typos, one-off names) jumps above almost the whole built-in list. The saved `last` time is never used, so old words never fade. The built-in order comes from film dialogue ("বাংলাদেশ" is word 12,190; "রিকভারি" is missing). The word before the cursor only helps if the user typed that exact pair before.

| Id | Where | Change |
|---|---|---|
| D1 | `Suggester` | Runs off the main thread, debounced (B1). |
| D2 | new `suggest/BanglaText.kt` | One `normalize(word)` used everywhere: loading word and pair lists, the typed prefix, `UserDictionary.learn`, and every lookup. Rules: Unicode NFC (keeps ড় ঢ় য় as letter + nukta, the form NexBoard already types and stores; makes ো ৌ single code points); one apostrophe form ('). For matching only, also drop ZWJ / ZWNJ from the lookup key; the word itself is stored and shown as typed. Text typed by other keyboards (precomposed U+09DF) then matches. |
| D3 | `Suggester.suggest`, new `suggest/TypoVariants.kt` | Help for a mistyped letter, see D3 below. Suggestions only, never automatic replacement. |
| D4 | `assets/words_bn.txt`, `words_en.txt`, new `tools/build_wordlists.py` | New, bigger lists with a better order, see D4/D5 below. |
| D5 | new `assets/pairs_bn.txt`, `pairs_en.txt`, new `suggest/PairList.kt` | Built-in next words, see D4/D5 below. |
| D6 | `Suggester.suggest`, `UserDictionary.wordsStartingWith` | `WordList.complete` is called twice per request; call it once. `wordsStartingWith` scans every learned word on each key; keep a sorted map per language (`TreeMap`) and read only the prefix range (`subMap(prefix, prefix + '\uFFFF')`). |
| D7 | `Suggester.suggest`, `UserDictionary` | New scoring, see D7 below. |
| D8 | `SettingsActivity`, `UserDictionary` | "Learn from a text file", see D8 below. |
| D9 | `ToolbarView` suggestion slots, `UserDictionary` | Long-press a suggestion to remove it, see D9 below. |

### D3. Help for a mistyped letter

Applies when the typed prefix has 2 or more characters (after D2).

1. Build the variants of the prefix that are one edit away, at most 300 (stop when reached):
   - replace one character with each character it is confused with (list below), in both directions;
   - replace one character with each neighbour key's output on the active layout: keys next to it in the same row, keys in the row above or below whose centre is less than one key width away horizontally, and the other output of the same key (normal ↔ shifted; on Probhat this covers pairs such as দ/ধ, ত/থ, ক/খ);
   - delete one character;
   - swap two neighbouring characters;
   - insert ্ (hasanta) or ় (nukta) at any position.
2. Bangla confusion list (both directions): ি/ী, ু/ূ, ই/ঈ, উ/ঊ, স/শ/ষ, ন/ণ, জ/য, র/ড় (ড় is ড + ় after D2), ত/ৎ, ঙ/ং, ে/ৈ, ো/ৌ, ঋ/রি. English uses layout neighbours only.
3. For each variant, `WordList.complete(variant, 8)` and the user's words starting with it. Score each found word as in D7, then divide by 4. A word that already matches the exact prefix keeps its exact score (no double counting).
4. Merge with the exact-prefix results and sort. The typed text itself is never shown as a suggestion (as now).

Neighbours come from NexBoard's own layout data (the key rows `LayoutFactory` builds for `BanglaProbhatLanguage` and `EnglishLanguage`), computed once per layout and cached. Must run under 5 ms per request on the background thread; check with `SystemClock.elapsedRealtimeNanos()` in a debug log.

Check: type "আমী" → "আমি" is in the three slots. Type "শরকার" → "সরকার" is in the three slots. Type "কর" → normal completions still come first.

### D4 / D5. New word lists and built-in next words

Write `tools/build_wordlists.py` (Python 3, run on the PC: `pip install pyarrow huggingface_hub`). Downloads go to `tools/data/`; add `tools/data/` to `.gitignore` (create the file if the project has none). The script prints what it downloads and the counts it writes. Never put the downloaded files in the APK or git.

Inputs:
1. Film subtitles word counts (chat-like): `https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/bn/bn_full.txt` and `.../2018/en/en_full.txt`. Format: `word count` per line (bn_full: about 100,000 lines, 2.6 million words of text). Licence CC BY-SA 4.0. This is the source of today's lists.
2. Wikipedia text (wide vocabulary, full sentences for pairs), Hugging Face dataset `wikimedia/wikipedia`, folders `20231101.bn` (Bangla, two parquet files of about 192 MB and 151 MB) and `20231101.simple` (Simple English). Column `text`. Licence CC BY-SA 3.0 / GFDL. Get the file names with `huggingface_hub.list_repo_files("wikimedia/wikipedia", repo_type="dataset")` filtered by the folder, then `hf_hub_download(..., repo_type="dataset", local_dir="tools/data")`. Read with `pyarrow.parquet` in batches (`iter_batches`), not all at once.
3. If Hugging Face cannot be reached: use `https://dumps.wikimedia.org/bnwiki/latest/bnwiki-latest-pages-articles.xml.bz2` (and `simplewiki`), extracted with `pip install wikiextractor`. If no download works at all, tell the user the exact URLs above to download in a browser into `tools/data/`, then run the script again. Do not stop the rest of the work for this.

Steps (same for bn and en; English words are matched lower-case, but the most common spelling is kept, so "I" and "Monday" keep their capitals):
1. Split text into sentences at `।` `॥` `?` `!` `.` and line breaks. Inside a sentence, a word is a run of word characters by the same rule as `WordText.isWordChar` (letters, combining marks, ZWJ, ZWNJ, an apostrophe between letters). A word touching a digit, `@`, `/`, `_`, `#` or `:` is dropped and also breaks the pair chain.
2. Normalize every word with the D2 rules (same as `BanglaText.normalize`, written again in Python: NFC, `’` → `'`).
3. Keep for Bangla: only characters U+0980–U+09FF (no Bangla digits U+09E6–U+09EF, no `।` `॥`) plus ZWJ / ZWNJ; must start with a letter (not a vowel sign, hasanta or nukta); length 1–30. Keep for English: letters A–Z and inner apostrophes only.
4. Word score: `0.5 × subtitles count per million + 0.5 × Wikipedia count per million`. Keep words with subtitles count ≥ 3 or Wikipedia count ≥ 5.
5. `words_bn.txt`: top 100,000 by score. `words_en.txt`: top 50,000. Every word of the current list (normalized) stays: append any that fell out, at the end. One word per line, best first.
6. Pairs: count "word → next word" inside sentences of the Wikipedia text, both words in the new list. Keep pairs seen ≥ 3 times. For each of the top 20,000 words, keep up to 6 next words, most frequent first. `pairs_bn.txt` / `pairs_en.txt`: one line per word, `word<TAB>next1 next2 … next6`.
7. First line of each file: `# Built <date> by tools/build_wordlists.py from hermitdave/FrequencyWords (OpenSubtitles 2018, CC BY-SA 4.0) and Wikipedia 20231101 (CC BY-SA 3.0). Most frequent first.` (`WordList` already skips `#` lines; `PairList` must too.)
8. Expected size: `words_bn.txt` about 2.5 MB, `pairs_bn.txt` 2–4 MB. If a file is much larger, lower the limits in steps 5–6 rather than shipping it.

App side:
- `WordList`: unchanged format. To save memory, when a key equals its word (all Bangla words), reuse the same `String` object for both arrays.
- `PairList` (new): loads `pairs_<lang>.txt` on the same background thread as the word lists into `HashMap<String, Array<String>>` (key normalized, lower-case for English). `next(prev)` returns the array, or an empty one.
- Wikipedia pairs are formal written Bangla. Chat-style next words come from the user's own pairs (learned while typing, and D8). D7 ranks the user's own pairs above built-in ones.

Check (after Settings → Clear dictionary, so only built-in data is used): type "আমি" and a space → the strip shows next words. Type "রিক" → "রিকভারি" appears if it reached the new list; if not, D8 teaches it. "বাংলাদেশ" appears after "বাংলা".

### D7. New scoring (fixes the order)

All scores in one function in `Suggester`. For a candidate word `w`, previous word `p` (may be null):

| Part | Value |
|---|---|
| Built-in word | `1,000,000 / (rank + 100)` (as now; rank from the new list); 0 if not in the list |
| User word | `1,200 × min(count, 8) × fade(last)` |
| Built-in pair `p → w` | `12,000 × (6 − position) / 6`, position 0–5 in `pairs_<lang>.txt` (12,000 for the most common next word, 2,000 for the sixth) |
| User pair `p → w` | `15,000 × min(pairCount, 5) × fade(pairLast)` |
| Typo variant (D3) | total of the above ÷ 4 |

- `fade(last) = 0.5 ^ (days since last use / 60)`: a word or pair not used for two months counts half.
- A learned word that is not in the built-in list is shown only when its count is 2 or more. This hides one-off typos and names; old typos with count 1 already in the user's dictionary vanish from suggestions on their own.
- A picked suggestion counts 2 (`learn(word, previous, weight = 2)`), so a word the user chose is valid at once. Typed words count 1.
- Next word (nothing typed after a space): candidates are the built-in pairs of `p` plus, when "personalized" is on, the user's pairs of `p`. Score = built-in pair + user pair + built-in word ÷ 10 (tie-breaker). Shown whenever "Next-word suggestions" is on; "personalized" off only removes the user parts. No previous word (start of the text, after `.` `?` `!` `।` or a new line): no next-word suggestions; the toolbar buttons show, as now.
- `UserDictionary` keeps `last` in memory next to each count (load it in `loadAll`; it is already in the database).

Check: type a made-up word once ("ঝকঝকা") and finish it with space; then type "ঝক" → it does not appear. Type it a second time → it appears. Type "আমি" and a space, then "ক" → a word that often follows "আমি" (from `pairs_bn.txt` or the user's own pairs) is in the three slots.

### D8. Learn from a text file

Settings → Text correction → a new "Learn from a text file" button under "Clear dictionary". Opens the system file picker (`ACTION_OPEN_DOCUMENT`, type `text/plain`). The file is read on the `UserDictionary` background thread, split into sentences and words with the same rules as D4 step 1, and every word and pair that passes `WordText.learnable` is learned with weight 1, in one database transaction (`learnBatch`). Files over 5 MB are refused with a message. When done: a toast "Learned N words". The text never leaves the phone and is not stored; only word and pair counts are kept, as with typing. It runs even while "Pause learning" is on, because the user started it.

Purpose: the user can feed text they wrote themselves (for example their own saved replies or notes) so next words match how they write. Check: a file with the line "আপনার আইডি রিকভারি করা হবে" learned twice → after "আপনার", "আইডি" is in the next-word slots.

### D9. Remove a suggestion

Long-press a word in the suggestion strip (or in `MoreSuggestionsView`): for up to 4 seconds the three slots show the word, "Remove" and "Cancel". "Remove" removes it from suggestions; "Cancel", the timeout or any key brings the suggestions back. `UserDictionary.block(lang, word)` deletes the learned word and every learned pair that ends in it, and adds the word to a new `blocked` table (database version 2; `onUpgrade` creates the table). `Suggester` skips blocked words, built-in ones too. "Clear dictionary" also clears the `blocked` table.

---

## Part E: settings screen, in groups, dark

Decided by the user (2026-12-19): today all settings sit on one long page of cards with many bright teal buttons, which looks messy. New look: a main page that lists the groups; each group opens its own page. Dark everywhere, in the keyboard's navy colours. Same settings, same keys, same defaults: only the layout changes.

### E1. Structure

Main page, top to bottom:
1. Title "NexBoard" (28 sp, bold) and the subtitle (as now).
2. Status card: the status line (as `updateStatus` now). Only while NexBoard is not the current keyboard, the needed button under it ("1. Enable NexBoard" or "2. Switch to NexBoard"), filled accent. When NexBoard is current: a green dot and "NexBoard is your current keyboard", no buttons.
3. "Try typing here" field (the current test field).
4. One rounded card listing the groups. Each row: a 40 dp round icon tile, title (16 sp), one-line summary (13 sp, grey), and a › chevron. Tap opens the group page.
5. Footer: "Version x.y.z" (as now).

Groups (rows on the main page, in this order) and what each page holds. Items under a small subheader share one card on that page:

| Group (summary line) | Page content |
|---|---|
| Appearance & layout ("Number row, keyboard height, Enter key") | Number row · Large number row · Hide long-press hints · Keyboard height (portrait) · Keyboard height (landscape) · Always show the Enter button |
| Keys ("Long press, key popup, vibration, sound, space bar") | **Press**: Long-press duration · **Key popup**: Key popup animation · Key popup stay time · **Feedback**: Key vibration · Key sound · **Space bar**: Space-bar cursor: long-press delay · Space-bar cursor: speed |
| Text correction ("Suggestions and learning") | **Suggestions**: Show suggestions · Personalized suggestions · Next-word suggestions · **Learning**: Pause learning · Learned words: N (info) · Learn from a text file (D8, when built) · Clear dictionary (red text, confirm dialog as now) |
| Voice & AI ("Microphone, voice typing, Gemini key, models") | **Voice**: Microphone (shows "Allowed", or tap to ask for the permission) · Voice typing (Fast (phone) / Audio to AI, with the current explanation as summary) · **AI**: AI provider: Gemini (info) · Gemini API key · Test Gemini (the result shows as the row's summary) · **Models**: Main model · Backup model · **Your writing**: Your style for client messages · Messages you wrote before |
| Clipboard ("How long copied text is kept") | Keep copied text for, with the current note as summary |
| Advanced ("Tap log, reset") | Log taps (C debug aid, off) · Reset to defaults (confirm dialog first: "Reset the keyboard settings to their defaults? AI settings, keys, learned words and the clipboard stay." (reset clears only the `barta_settings` file, as now), then as now: the keyboard language stays) |

A later phase adds its own group row the same way (Sync in phase 7: sync token, Sync now; themes in phase 6 go into Appearance & layout).

### E2. Rows

- Switch row: title, optional summary, switch on the right; the whole row toggles it (as now).
- Value row (every slider today): title, the current value under it in accent ("230 ms", "80%"). Tap opens a dialog with the title, the value in large text, a slider with the same min / max / step as now, and Cancel / OK. Only OK saves.
- Choice row (vibration, sound, clipboard keep, voice typing): title, the current choice as summary. Tap opens a single-choice dialog; picking saves and closes.
- Text row (models, style, examples): title, the first line of the current value as summary (or "Not set"). Tap opens a dialog with the text field (one line for models, 3–8 lines for style and examples) and Cancel / Save. No Save buttons on the page itself.
- Key row (Gemini API key; the sync token later): title, the masked value or "Not set". Tap opens a dialog with a password field and an eye icon that shows the typed text, and Remove / Cancel / Save. The saved key is never shown in full (keep `SecureStore.mask`). Keep the current Toast after Save.
- Action row (Test Gemini, Learn from a text file, Clear dictionary, Reset to defaults): title in normal or red text, optional summary. No filled buttons inside group pages.
- Info row: title and value, not tappable.
- Rows are at least 56 dp high, 16 dp side padding, separated by 1 dp dividers inside the card.

### E3. Navigation

- Keep one `SettingsActivity` (the keyboard's ⋯ button and the launcher open it). Add a top bar: back arrow (`ic_back`) and the page title (20 sp); on the main page no arrow and no bar title (the big title shows instead).
- `enum class SettingsPage { MAIN, LAYOUT, KEYS, TEXT, VOICE_AI, CLIPBOARD, ADVANCED }`. `showPage(page)` clears `refreshers`, removes the old page's views, builds the new one and scrolls to the top.
- Back: an `OnBackPressedCallback` that is enabled only off the main page and goes back to MAIN; on the main page system back closes the activity (predictive back keeps working).
- Save the current page in `onSaveInstanceState` and restore it, so a rotation stays on the same page.
- Keep the window-insets padding (targetSdk 35 draws edge to edge) and the refresh on `onResume` / `onWindowFocusChanged` / the permission result.
- Code layout: move the row builders out of the activity into `settings/SettingsRows.kt`, one function per page in `settings/SettingsPages.kt`, the activity only hosts. Reuse the existing logic of each row (prefs reads and writes, `AiSettings`, `SecureStore`, `AiRunner`, `PhoneSpeech`). Do not add the AndroidX Preference library.

### E4. Dark theme

| Use | Colour |
|---|---|
| Page and status/navigation bar background | `settings_background` #111320 (as now) |
| Cards | `settings_card` #191B28 (as now) |
| Icon tiles, dialog background | new `settings_raised` #232638 |
| Dividers | new `settings_divider` #262938 |
| Text / summary | `settings_text` #EDEDF0 / `settings_subtext` #9A9DA8 (as now) |
| Accent (switch on, values, links, the one filled button) | `settings_accent` #80CBC4 (as now) |
| Danger text (Clear dictionary, Remove key, Reset) | new `settings_danger` #EF9A9A |
| Switch off track | new `settings_switch_off` #3A3D4D |

- In `themes.xml`, add `materialAlertDialogTheme` → a new `ThemeOverlay.NexBoard.Dialog` (parent `ThemeOverlay.Material3.MaterialAlertDialog`) with `colorSurface` = `settings_raised`, `colorOnSurface` = `settings_text`, `colorPrimary` = `settings_accent`, so every dialog is dark. Build all dialogs with `MaterialAlertDialogBuilder`.
- Set `android:windowLightStatusBar` and `android:windowLightNavigationBar` to false (light icons on the dark bars).
- Text fields inside dialogs: `TextInputLayout` outlined style, box stroke accent when focused, text `settings_text`, hint `settings_subtext`.
- Group icons: vector drawables from Google's Material Symbols (Apache-2.0), outlined, tinted accent: palette (Appearance & layout), keyboard (Keys), spellcheck (Text correction), mic or `ic_ai` (Voice & AI), `ic_clipboard` (Clipboard), tune (Advanced). Add the licence line to `docs/ARCHITECTURE.md`.
- No white or light surface anywhere in the app (the system's own "Enable" and keyboard-picker screens are not NexBoard's and stay as they are).

### E5. Check

- Make a list of every setting on the old page (the 18 `KeyboardSettings` fields shown today, all but `languageId`, plus mic, voice typing, Gemini key, Test Gemini, two models, style, examples, learned-words count, Clear dictionary, Reset). Each one is on exactly one new page, with the same preference key and default. Change one setting per group and check the keyboard follows it.
- On the phone: open each group, rotate on a sub-page (stays there), back goes to the main page, back again closes. Every dialog is dark. The Gemini key is never shown in full after Save.
- Settings already saved on the phone keep their values after the update (keys and files are unchanged, so nothing migrates).

---

---

## Part F: key positions matched to Likhun (the user's main typing problem)

Added 2026-12-19 (second session). The user's words: typing in NexBoard has many mistakes although they type normally; on their old keyboard **Likhun** (`D:\keyboards\likhun`) the same typing is perfect. Likhun is the reference for typing feel. Ridmik stays the reference for the look.

Why Likhun is accurate: its touch code is AOSP LatinIME, almost unchanged. NexBoard already follows the same rules (commit on release, 8 dp hysteresis, rolling commit, gaps go to the nearest key; see C4, C5). On the Probhat layout Likhun has no proximity correction (`enableProximityCharsCorrection` is set only for the English `alphabet` element), and its autocorrect is off by default. So nothing on Likhun quietly fixes Bangla typos: its accuracy comes from where the keys are. NexBoard's third row is in a different place.

Measured (facts only, no code copied): Likhun `res/xml/rows_bangla_provat.xml`, `rows_qwerty.xml`; the Ridmik screenshots in `Reference/` show the same widths.

| Row | Likhun / Ridmik | NexBoard v0.6.8 | Effect |
|---|---|---|---|
| Bangla row 1 (12 keys) | 8.33 % each | same | none |
| Bangla row 2 (9 keys) | 10 % each, starts at 5 % | same (0.5 spacers) | none |
| Bangla row 3 | shift 14 %, 9 keys at 8 %, ⌫ 14 % | shift 10 %, 9 keys at 8.33 %, ⌫ 15 % | keys sit left: য় 3.8 % (about 16 dp on the S25, half a key), শ 3.5 %, চ 3.2 %, আ 2.8 % … ্ 1.2 %. A tap on the centre of Likhun's য় lands on the right edge of NexBoard's য়, so a small drift right types শ (and শ→চ, চ→আ, আ→ব) |
| English row 1 / row 2 | 10 % each; row 2 starts at 5 % | same | none |
| English row 3 | shift 15 %, 7 keys at 10 %, ⌫ 15 % | shift 13 %, 7 keys at 10 %, ⌫ 17 % | z … m sit 2 % (about 8 dp) left |

### F1. Third-row widths (v0.7.0, do first) — built 2026-12-20

- `language/BanglaProbhatLanguage.kt`, row 3: shift `width = 1.75f`, the nine letter keys `1f`, ⌫ `width = 1.75f` (12.5 units: 14 % / 8 % / 14 %).
- `language/EnglishLanguage.kt`, row 3: shift `width = 1.5f`, the seven letter keys `1f`, ⌫ `width = 1.5f` (10 units: 15 % / 10 % / 15 %).
- The user agreed (2026-12-19) that ⌫ gets a little narrower (Bangla 15 % → 14 %, English 17 % → 15 %). The ⌫ swipe-left (Delete all) keeps its 48 dp threshold.
- Nothing else changes: same keys, labels, hints, order, font.
- Check on the S25: hold each third-row key and compare the box centres with the Likhun numbers above (within 1 dp). Then the user types a few Bangla lines with many য়, শ, চ, আ, ব.
- Checked 2026-12-20 on the TECNO KL4 (360 dp wide), v0.7.0: adb taps on the centres of Likhun's third-row keys typed য় শ চ আ ব ন ম ৃ ্ and z x c v b n m, each within 1.2 dp of NexBoard's key centre (before: up to about 14 dp off on this phone). Still to do: the user types normally, then read the `NexBoardTaps` log.

### F2. Tap log (v0.7.0, with F1) — built 2026-12-20

The debug "Log taps" setting from Part C (off by default, tag `NexBoardTaps`: x, y, key chosen, key under the down point, down-to-up ms). Build it with F1, before Part E: put it on the current settings page for now and move it to Advanced when Part E is built. It shows whether mistakes still drift to one side after F1.

Built as: Settings → Advanced → Log taps (key `log_taps`). One line per tap: `tap|roll|popup:<choice>|slide|switch|swipe key='…' down='…' row=N at=x,y up=x,y dx=… dy=… ms=…` (dp from the keyboard's top left; dx/dy = down point minus the chosen key's centre). Read it with `adb logcat -s NexBoardTaps`. A `popup:` line with a short `ms` means a long press that was meant as a tap.

### F3. Keyboard height (waits for the user's screenshots)

Likhun's default height is 205.6 dp (`config_default_keyboard_height`); NexBoard at 80 % with the number row is about 250 dp, so NexBoard's rows are taller and sit differently up and down. Do not change it yet: the user may have changed the height in Likhun. If the user sends screenshots of Likhun on the S25 (Probhat page and English page), measure the row heights and gaps from them and offer the matching "Keyboard height" value (or new defaults) to the user.

### Open questions (ask the user when F1 is done)

1. Is Likhun still on the S25? If yes: two screenshots (Probhat and English pages) for F3.
2. In Likhun, a long press on র gives ্র, র্, ৰ, ৱ, র‍্য, and on এ gives ঞ. NexBoard's র gives only ড়. Did the user use these? If yes, add them to NexBoard's র popup (after the hint).

Not needed (user, 2026-12-19): phonetic / Banglish. NexBoard keeps only English and direct Bangla (Probhat), as in the handoff.

---

## Order of work

Changed 2026-12-19 (second session): Part F first, because tap mistakes are the user's main problem. The rest keeps its order.

1. v0.7.0: F1 + F2 (third-row widths, tap log).
2. v0.7.1: A1 (clock) + B2 + B3 + B4. Small changes, biggest visible effect on smoothness.
3. v0.7.2: Part E (settings in groups, dark). Before C and D, so their new settings rows (Learn from a text file) go straight into the new pages; Log taps moves to Advanced here.
4. v0.7.3: C2 + C3 (space bar: a short slide types a space, language switches only on a long slide). C1 is dropped.
5. v0.7.4: B1 + D1 + D6 (suggestions off the main thread, debounced).
6. v0.7.5: D2 + D7 + D9 (normalization, new scoring, remove a suggestion).
7. v0.7.6: D4 + D5 (build script, new lists, built-in next words).
8. v0.7.7: D3 + D8 (typo help, learn from a text file).
9. v0.7.8: B7 + B8, then B6 (text cache, local caps, idle undo snapshot).
10. v0.7.9: A2 + A3 (preview size, position, look).
11. v0.7.10: B5 (cached key drawing).
12. Only if still needed: A5. F3 whenever the user's screenshots arrive.

Built 2026-12-20 (checked on the TECNO KL4, Android 14, 360 dp wide):
- Steps 1–2 as v0.7.0 / v0.7.1; steps 3–11 together as v0.7.2 (versionCode 27).
- Part E: all six group pages open, values / choices / texts / key edit in dark dialogs, back returns to the main page, the status card shows the green dot.
- C2 / C3: two short sideways drifts on space typed two spaces; a long slide switched to Probhat; no flick rule.
- D3: "আমী" → আমি in the slots; "শরকার" → সরকার in the middle slot; "thw" → the / that / this.
- D4 / D5: new lists written by `tools/build_wordlists.py` (words_bn 100,000, pairs_bn 18,075 words with next words; বাংলাদেশ is now rank 220, রিকভারি is in the list).
- D9: long-press "this" → this | Remove | Cancel; Remove took it out of the strip.
- A2 / A3: preview box 120–122 dp tall, bottom 50 dp below the key top, key + 8 dp wide (screenshot).
- B6–B8: typing, ⌫, suggestions after a cursor change still right; no crash in logcat.
- Not checked yet (needs the S25 or the user's eyes): HWUI bars while typing fast (Part B check), the 10× animator-scale comparison with the reference (A1), and D8 with a real file.

## Do not

- Do not change key positions, layouts, labels or the Kalpurush font, except the third-row widths in F1 (and F3 if the user agrees).
- Do not add autocorrect, swipe typing or phonetic input (handoff: left out). D3 only adds suggestions; nothing is replaced unless the user taps it.
- Do not change password-field behaviour (types normally, learns nothing).
- Do not add analytics, network calls or ads to the keyboard path. The build script runs on the PC only.
- Do not copy code, dictionaries or assets from other keyboard apps.
- Do not commit `tools/data/` or put downloaded corpora in the APK.

## The user's answers (2026-12-19), already applied above

1. Reference theme: family A (Nightfall / Basic / Midnight type). → A0, A2: family A only.
2. Space slide: switch language only on a long slide. → C3.
3. Suggestion problems, in their order: next words do not come; no help when a letter is mistyped; wrong order. → D5, D3, D7 (plus D8, D9).
4. Settings screen: grouped pages and a dark look. → Part E.
5. Long-press: replaced by answer 9 below.

### Second session, 2026-12-19

6. The keyboard whose typing is perfect for the user is Likhun, not Ridmik. → Part F.
7. Only English and direct Bangla (Probhat); no phonetic / Banglish. → Part F, last line.
8. A narrower ⌫ is fine (Bangla 15 % → 14 %, English 17 % → 15 %). → F1.
9. Long-press: the user sets it in Settings themselves. → C1 dropped, the default stays 230 ms.
10. AI main model stays `gemini-3.5-flash-lite` (already the default since v0.6.8; nothing to change).
