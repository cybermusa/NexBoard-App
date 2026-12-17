# Barta: code layout

Plan and decisions: `Reference/handoff.md`. This file only says where the code lives and where each later phase plugs in.

## Build
- Open the project folder in Android Studio and press Run with the phone connected (USB debugging).
- Same toolchain as VoiceQuill: AGP 8.7.3, Kotlin 2.1.0, Gradle 8.11.1, compileSdk/targetSdk 35, minSdk 29.
- Installing an update stops the app's process, and some phones (seen on TECNO) then switch back to another keyboard. After `installDebug`, run `adb shell ime set com.barta.keyboard/.ime.BartaImeService` (in Git Bash set `MSYS_NO_PATHCONV=1`). Never `am start -S` (force-stop) while testing, for the same reason.
- Updates keep the phone's settings: every build is signed with `keystore/barta-debug.keystore` (a copy of this PC's Android Studio debug key). Install with `gradlew.bat installDebug` (an in-place update). Never uninstall first.
- Command line: `gradlew.bat assembleDebug` with `JAVA_HOME` set to a JDK 17–21 (Android Studio's JBR 21 works). Gradle 8.11 does not run on JDK 25.

## Packages (`app/src/main/java/com/barta/keyboard/`)
| Package | What is there |
|---|---|
| `ime` | `BartaImeService` (the InputMethodService: page, shift, editing, space cursor, panels), `EditorState` (what the focused field is), `TextEditing` (delete / cursor helpers), `UndoHistory` (Undo / Redo by field snapshots), `KeyFeedback` (vibration, sound) |
| `keyboard` | `Key` model, `LayoutFactory` (number row, symbols pages, bottom rows), `KeyboardView` (draws keys, handles touches), `PopupOverlayView` (key preview and long-press popup), `KeyboardTheme` |
| `language` | `InputLanguage` interface, `EnglishLanguage`, `BanglaProbhatLanguage`, `LanguageRegistry` (the list the space-bar swipe cycles through) |
| `toolbar` | `ToolbarView`: toggle, emoji, clipboard, text-edit, 123, AI, settings, mic; while typing the middle becomes the 3-slot suggestion strip (best in the middle, ••• under it) |
| `panel` | `EditPadView` (text-edit pad), `ClipboardPanelView`, `EmojiPanelView` + `EmojiSearchBar`, `MoreSuggestionsView`, `PanelSupport` (`PanelActions`, `KeyAreaLayout`) |
| `clipboard` | `ClipboardHistory` (local only, `files/clipboard.json`; sensitive clips in memory only) |
| `ai` | Voice and AI: provider, prompts, encrypted keys, recorder (see phase 4 below) |
| `emoji` | `EmojiData`: reads `assets/emoji.txt` (made from Unicode's emoji-test.txt, Emoji 18.0), recent emojis, search by English name |
| `suggest` | `WordText` (word under the cursor, what may be learned), `WordList` (built-in `assets/words_bn.txt` / `words_en.txt`, 30,000 words each, from hermitdave/FrequencyWords, CC-BY-SA 4.0), `UserDictionary` (learned words and word pairs, `databases/user_dictionary.db`), `Suggester` (ranks completions and next words; no autocorrect) |
| `settings` | `KeyboardSettings` (preference keys and defaults), `SettingsActivity` |

## Where later phases plug in
1. **Bangla Probhat (phase 2, done)**: `BanglaProbhatLanguage` (keys use `Key.shiftLabel` / `Key.shiftHint`, `hasLetterCase = false`); numpad is `KeyboardPage.NUMPAD` (Bangla digits from the toolbar 123 button, English digits in number and phone fields).
2. **Toolbar pages (phase 3, done)**: panels cover the `KeyboardView` inside `KeyAreaLayout` at the same height. Emoji search types on the English keys while `EmojiSearchBar` replaces the toolbar. The GIF tab (last phase) shows a placeholder message.
3. **Voice and AI (phase 4, built)**: package `ai`: `AiProvider` interface + `GeminiProvider` (ported from VoiceQuill), `AiPrompts` (Bangla gets its own rules; the client style guide applies only to English and Vietnamese), `GoogleTranslate` (official v2 API, Vietnamese → English check only), `SecureStore` (keys encrypted with the Android Keystore), `AiSettings`, `AudioRecorder`, `AiRunner`. Panels: `VoicePanelView` (বাংলা / EN / VI, Listen) and `AiPanelView` (✨). Results go in through `insertText` / `replaceAiSource`, so Undo covers them. Voice and AI are off in password fields.
4. **Suggestions (phase 5, done)**: `BartaImeService.refreshSuggestions` asks `Suggester` after every key and cursor move. Words are learned on space, Enter, punctuation and suggestion taps, only when `learningOn()`: not in password fields, not with `IME_FLAG_NO_PERSONALIZED_LEARNING`, not in email/URL/no-suggestion fields, not while "Pause learning" is on, and never words with digits, @ or other token glue. Phase 6 sync can read `UserDictionary`'s tables.
5. **Sync (phase 6)**: client code in a new `sync` package, run from settings / a daily job, not from the service.
6. **Themes (phase 7)**: more `KeyboardTheme` values; `navy` stays the default.

## Behaviour notes
- Height: a letter row is 68 dp × portrait % (46 dp × landscape %). Default 80 %. The number row is 0.6 of a row (0.85 when "Large number row" is on).
- The symbols pages always show the digit row, even with the number row off, so digits stay reachable.
- Space bar: tap = space. Slide (v0.6.1, like Ridmik): once the finger is past the touch slop (about 8 dp) sideways, `PopupOverlayView.showSlide` puts a box right on top of the space bar, as wide as it and 60 % of a key preview tall (0.6 x 1.94 key heights), with the language names in a row one box-width apart (current in the middle, the +1 language on the left, the -1 one on the right), bold, moving 1:1 with the finger (clamped to one box-width) and cut 16 dp inside the box's sides. The box grows and shrinks like a key preview. Release at >= 20 dp (`KeyboardView.SPACE_SWITCH_DP`, the user's choice over Ridmik's 0.8 x space width) or a quick flick switches language: the names glide on to the new one (animMs x 10/7 = 100 ms, decelerate), then the box shrinks away; a shorter slide springs back and types nothing. `endSlide` runs before `onSpaceSwipe`, because the layout rebuild calls `hideAll`, which keeps a released slide. Hold still (1000 ms) then slide = move the cursor (one character per 1500/speed dp, speed 150 → 10 dp); any move past the touch slop first cancels that wait, so a slide never becomes a cursor move and a cursor move never switches language.
- Look (v0.5.3, matched to Ridmik on the same phone): labels #D1D1D4 (not pure white) and set a little below the key's middle; hints bold on the English letter keys, regular elsewhere. Toolbar icons are Barta's own filled drawables `ic_tb_*` (AI keeps its green; mic is `kb_toolbar_mic`); the old outline icons `ic_mic`, `ic_more`, `ic_clipboard`, `ic_text_edit`, `ic_ai` are no longer used by the toolbar.
- Bangla font (v0.5.4): Bangla text on keys, hints, popups, the space bar and suggestions is drawn in Kalpurush (`res/font/kalpurush.ttf`, SIL OFL 1.0, from omicronlab.com), the same look as Ridmik's Bangla keys; Latin stays in the system font. See `keyboard/BanglaFont.kt`. Kalpurush has no no-break space, so a lone vowel sign is shaped on Kalpurush's own ◌ and drawn without that glyph (TextRunShaper, Android 12+; older phones use the system font for those keys).
- Cut / Copy / Paste (long-press x / c / v, text-edit pad) go through the clipboard in `BartaImeService.contextAction` (getSelectedText + commitText), because many apps ignore performContextMenuAction. In password fields copying is left to the app (so it stays blocked).
- T (toolbar toggle) goes back to the letter keys from any panel and from the numpad and symbols pages.
- Motion: in the emoji panel a sideways swipe on the grid turns to the next / previous category (EmojiPanelView.SwipeFrame).
- Key preview (v0.6.0: the only style; Smooth / Linear / Bounce / Fade and the style setting were removed): no fade; each press gets its own preview, 98 % -> 100 % in 17 ms (decelerate), on release 100 % -> 94 % in 53 ms (accelerate), then gone. The shrink waits for the grow. Sliding to another key: the old preview shrinks while the new one grows; the new key counts only 8 dp past the old key's edge (`KeyboardView.movedOffKey`). Released keys lose the pressed colour at once. Time-based drawing in `PopupOverlayView.drawPreviews`, pooled objects, no animators. Model: AOSP LatinIME key preview (Apache 2.0). Shape (measured on Ridmik on the TECNO with a screen recording): a tall box a shade lighter than the key (`blendARGB(key, popup, 0.25)`), key width + 15 dp, from 1.14 key heights above the key down over 80 % of the key; the letter is 82 % of the key height, centred above the key; only the height scales; the letter key under it keeps its normal colour. The long-press popup appears at once and fades out in animMs x 10/7 (100 ms).
- Popup settings (v0.6.0): "Key popup animation" (0–300 ms, default 70 = 17 ms grow + 53 ms shrink, scaled; 0 = off) and "Key popup stay time" (0–500 ms, default 0). The old `popup_anim_style` pref (up to v0.5.9) may still be saved on a phone; nothing reads it.
- Cut / Copy with nothing selected take the whole text box, like Ridmik (v0.5.8). They never fall back to the app's own Copy with an empty selection: that copied empty text and wiped the clipboard. Long-press x / c / v log to logcat tag `BartaKeys`.
- Shift: tap = one capital (teal), double tap or long-press = caps lock (teal with a bar). Auto-capital at sentence start when the field asks for it.
- Delete fires on press, repeats after 400 ms every 50 ms; a whole emoji is deleted at once, Bangla one code point at a time.
- Symbols page 2 (`=\<`) is not in the screenshots; it holds a common set of extra symbols.
