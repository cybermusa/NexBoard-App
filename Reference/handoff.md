# Hand-off: NexBoard, a personal Android keyboard (replaces Ridmik + VoiceQuill)

Status: plan finalized with the user on 2026-12-16. Read this whole file before writing any code.

Current work plan (2026-12-19): `Reference/REFERENCE_PARITY_SPEC.md` (v0.7: smoother key preview, tap accuracy, suggestions, grouped dark settings). Where it changes something below, it says so, and it wins. Built 2026-12-20 up to v0.7.2 (all but A5 and F3); see the spec's status line. v0.7.3 (2026-12-22, the user's requests): all settings on one screen with groups that open in place and the keyboard as a live preview, ?123 switches on press (fast "?" was lost), Learned / Removed words lists, a typing report without the text, closest word first for a one-letter typo. v0.7.4 (2026-12-22, the user's requests): ্য on the য় key, Switch keyboard on the status card, colours and animation for the settings groups, the keypad only from the test field, Backup & sync (file on the phone, Google Drive, password lock). v0.7.5 (2026-12-22, the user's requests): open groups marked by a soft colour without a border, a backup password of any length, an update offer from GitHub releases, nothing personal in the AI prompt. Typing reference: Likhun, the user's old keyboard whose typing feels perfect to them. v0.7.6 (2026-12-22, the user's requests): Banglish in voice typing and ✨, the user's AI instructions for every language, paragraphs by topic, backup models asked beside a slow main one. v0.7.7 (2026-12-22, the user's requests): sync through Google's own window ("Connect Google Drive") instead of picking a file, and "Get a Gemini API key" while no key is set.

## About the user
- Talk to them in Bangla, short and clear. All app/UI text in English (strings.xml).
- Phone: Samsung S25 Ultra. Builds and installs from Android Studio over USB debugging (Play Protect blocked the sideloaded APK).
- Uses three Samsung spaces: Personal, Work profile, Secure Folder.
  - The user thinks Secure Folder probably uses the Personal keyboard, and the Work profile needs its own install. (Update 2026-12-17.)
  - Where a separate install is needed, the user installs it there and pastes the keys into each one by hand. Profiles share data only through Backup and sync, described below.
  - Check this on the phone as part of the last phase (sync), after everything else works.
- VoiceQuill is already uninstalled (2026-12-17). Ridmik stays installed for now.
- Personal use only, never published.

## App identity
- App name: **NexBoard** (বার্তা). The launcher label is "NexBoard", in English like the rest of the UI.
- Package name: `com.cybermusa.nexboard`

## Goal
A new, separate Android app: a full keyboard (InputMethodService) that looks and works like Ridmik Keyboard and also carries VoiceQuill's voice/AI features. After it works, the user uninstalls VoiceQuill and Ridmik.
- Do NOT decompile Ridmik or copy its code or assets. Match look and behaviour from the screenshots only.
- Open-source references are fine: AOSP LatinIME (Apache-2.0), HeliBoard (GPL-3.0, reference only).

## Screenshots
18 Ridmik screenshots in `Reference/` (the original plan said 19; one is missing, which is fine).
- Keyboard pages: English, Bangla, symbols, numpad, text-edit pad, clipboard, emoji.
- Settings pages: Appearance & layout, Text correction, Advanced.
- Read them for exact key positions and long-press hints.
- Also in `Reference/`: `লিখুন কিবোর্ড কোড বিশ্লেষণ ও নতুন কিবোর্ডের গাইড.md` and the `.docx`: the user's background notes on another keyboard. Background only; `REFERENCE_PARITY_SPEC.md` already holds everything NexBoard needs from them. Copy no code or data from that keyboard.

## Layouts (from the screenshots)

**Number row**
- On by default, toggle in settings.
- English page: 1–0 with Bangla digit hints. Bangla page: ১–০ with 1–0 hints.

**English (QWERTY)**
- Every key has a long-press hint in its corner:
  - q৳ w% e_ r; t< y> u+ i= o[ p]
  - a@ s# d& f* g- h! j? k( l)
  - z" b' n: m/
- Bottom row: ?123 | emoji | , | space "◀ English ▶" | . | enter.
- Shift turns teal when on; there is a caps state.

**Bangla = standard Probhat layout** (the space bar says "প্রভাত")
- Normal page (shift character in brackets):
  - Row 1: দ(ধ) ূ(ঊ) ী(ঈ) র(ড়) ট(ঠ) এ(ঐ) ু(উ) ি(ই) ও(ঔ) প(ফ) ে(ৈ) ো(ৌ)
  - Row 2: া(অ) স(ষ) ড(ঢ) ত(থ) গ(ঘ) হ(ঃ) জ(ঝ) ক(খ) ল(ং)
  - Row 3: shift য়(য) শ(ঢ়) চ(ছ) আ(ঋ) ব(ভ) ন(ণ) ম(ঙ) ্ ঁ ⌫. Check the last keys and the small hints against the screenshot.
- Bottom row: ?১২৩ | emoji | , | space "◀ প্রভাত ▶" | । | enter.
- Must handle hasanta (্) conjuncts correctly.

**Symbols pages (EN and BN)**
- Row: ⇥ ~ \ < > _ = [ ]
- Row: @ # ৳($) % & *(★) -(–) + ((<) )(>)
- Row: =\< (more symbols) ! " ' : ; / ? ⌫
- Bottom row: ABC or অকখ | , | space | . | enter.

**Numpad (123 toolbar button)**
- Left column: + - *
- 3×3 digit grid. Bangla digits by default; a "123" key switches to English digits.
- Right column: % | 123 | ⌫
- Bottom row: অকখ (back) | . | ০ | space | enter.

**Text-edit pad**
- Tall ← and → keys, ↑ and ↓ keys, and a Select toggle in the middle.
- Right column: Select all, Copy, Paste.
- Bottom row: line start |<, line end >|, delete.
- Also holds the new **Undo**, **Redo** and **Delete all** buttons (see Extras).

**Clipboard**
- Header: "Recent" and "Manage".
- 2-column cards, each with a pin.

**Emoji**
- Top tabs: search, recent, smileys, nature, food, activity, travel, objects, symbols, flags.
- 9-column grid, with a skin-tone picker on long-press.
- Bottom row: ABC | emoji tab | GIF tab | ⌫. No sticker tab.

**Toolbar**
- Buttons, left to right: toolbar toggle | emoji | clipboard | text-edit | 123 | AI ✨ | ⋯ settings | mic.
- Ridmik's theme store button and ⚽ button are left out.
- While typing, the toolbar turns into a 3-slot suggestion strip, with ••• under the middle slot for more. The toggle and mic stay visible.
- A ⌄ hide-keyboard button sits under the keyboard (Samsung nav bar).

**Default theme**
- Dark navy background, slightly lighter key caps, white labels, grey hints, teal active shift.
- More themes, plus a custom background image, can come later.

## Settings to include
- Number row: on by default.
- Large number row: off.
- Hide long-press hints: off.
- Keyboard height: separate values for portrait and landscape, both 80% by default.
- Always show the Enter button (no emoji on it): on.
- Key vibration and key sound: system defaults.
- Long-press duration: 230 ms. The user tunes it in Settings themselves (decided 2026-12-19; spec C1 dropped).
- Space-bar cursor: long-press delay 1000 ms, speed 150.
- Key popup (decided 2026-12-17): only the Quick popup style stays (it is the default). The other styles (Smooth, Linear, Bounce, Fade) are removed, and so is the style choice in settings. Settings keeps just two popup options: animation speed and stay time.
- Show suggestions, personalized suggestions, next-word suggestions: all on.
- Autocorrect: not built at all.
- Keys section: see "Keys and security".
- Settings screen look (decided 2026-12-19): a main page listing groups, each group on its own page, dark in the keyboard's navy colours. Details: spec Part E.

Left out: split keyboard, foldable split, physical-keyboard emoji, all phonetic options, theme store, stickers, swipe/glide typing, text-to-speech, incognito mode, one-handed mode (the user said it is not needed, 2026-12-17).

## Password fields
- NexBoard types normally in password fields. It never switches to another keyboard and never shows a popup or a mode change there. (The user hates how Xiaomi switches keyboards in password fields.)
- The only difference: what is typed there is silently not saved to the learning dictionary.

## Suggestions and learning
- Next-word and completion suggestions, starting from free English and Bangla word-frequency lists. Claude picks the lists after checking their licences; the user only needs them to be free.
- Learns from the user's typing: word counts and bigrams in a local database.
- Silently skips learning (no visible change) from:
  - password fields or fields that set IME_FLAG_NO_PERSONALIZED_LEARNING;
  - words containing digits or @, emails, OTPs.
- Settings: "Pause learning" and "Clear dictionary".

## Keys and security
Settings has two key fields (the Google Translate key was dropped on 2026-12-17; see Vietnamese):
1. **AI key**: for formatting, refining, translating and the Vietnamese check. Gemini for now; the AI provider must be swappable (see Voice and AI).
2. ~~Sync token~~: dropped on 2026-12-22, there is no own server (see Backup and sync).

Rules:
- Stored encrypted on the phone with Android Keystore.
- Shown masked (••••) in settings, with an eye icon to reveal.
- Never in Android's own backup (allowBackup off or excluded). Since 2026-12-22 the Gemini key may go into NexBoard's backup file, only when that file is locked with the password.
- Tip for the user (tell them in Bangla when they create the key): in Google Cloud, restrict the Translate key to "Cloud Translation API" only.

## Backup and sync (decided 2026-12-22, built in v0.7.4; replaces the cPanel/PHP server plan)
- No own server and no sync token. Sync goes through one file in the user's Google Drive, same Gmail on every phone; the same file format can also be saved on the phone. Since v0.7.7 that file is in NexBoard's hidden folder there, and the user connects it in Google's window.
- Password lock on by default, with an on/off switch and a short text that says when it is needed. Any password is allowed, even one digit.
- What syncs: learned words, removed words, settings, and the Gemini key only when the file is locked.
- What never syncs: clipboard history, tap log, recordings, the password.
- Once a day by itself, plus "Sync now". Details: `docs/ARCHITECTURE.md`, point 5.

## Clipboard history
- Local only.
- Sensitive clips (ClipDescription.EXTRA_IS_SENSITIVE, e.g. from password managers) are shown masked (••••) and deleted quickly.
- Other clips expire after a time set in settings. Pinned clips stay.

## GIF
- Low priority: the user rarely uses GIFs. Built in the last phase.
- Comes from an online GIF service. Claude picks GIPHY or Tenor at that time, after checking their current terms and free limits. Only a small cache is kept.
- Inserted with commitContent (InputConnectionCompat). Works only in apps that accept keyboard images: Messenger, WhatsApp and Telegram usually do.

## Voice and AI (ported from VoiceQuill)
- Source: D:\Code\Projects\VoiceQuill\app\src\main\java\com\voicequill\app\
  - Reuse GeminiClient.kt (REST; the user's own key; see "AI models" below), AudioRecorder.kt, Prompts.kt (style guide, compose, listen, refine with FIX/PRO/CASUAL/SHORT/TRANSLATE) and Prefs.kt.
  - Drop BubbleService, TextInserter and Accessibility entirely.
- Known problem in VoiceQuill today: it writes only English, never Bangla. Find the cause (language prefs, Prompts.compose or the style guide) before reusing that code.

**AI models** (changed 2026-12-19)
- Main model: `gemini-3.5-flash-lite` (Gemini 3.5 Flash-Lite). When the user set it on the S25, voice and AI answered in 2–3 s, about 10–12× faster than the old default `gemini-flash-lite-latest`.
- Backup model (when the main one is busy): `gemini-3.8-flash` (Gemini 3.8 Flash, Google's newest stable Flash; there is no "3.5 Flash"). The user chose it on 2026-12-19 over the old `gemini-flash-latest`.
- A phone that still has an old default saved moves to the new one. A model the user typed in settings stays.
- Live transcription (Audio to AI): `gemini-transcribe-live-1`, with `gemini-3.5-transcribe-live` as backup.
- Before keeping a default, check Google's model list for newer, faster models.

**AI provider**
- The user finds Gemini slow and will test other, possibly paid, AIs. Put the AI behind one interface, so a new provider is a new class plus a choice in settings ("AI provider" + its key). Start with Gemini only.
- Voice always goes through the AI.
- Voice speed (decided 2026-12-17): Gemini audio is slow. Test this first: the phone's own speech recognition turns speech into text, then the AI fixes punctuation, spelling and the mode/language. The phone's voice typing alone was rejected for poor punctuation and accuracy, but with the AI fixing it, it may be good enough. Keep the current audio-to-AI path as an option.
- If that test is not good enough, add a paid voice (speech-to-text) service as another option later.
- Voice speed, part 2 (decided 2026-12-17, after looking at the open-source app Voxa, which answers in 1–2 s): make the **"Audio to AI"** mode fast, so it can become the main mode. Fast (phone) stays as it is for now.
  - Live streaming: while the user speaks, the audio goes to Gemini's Live API (live transcription) over one open connection, so the text is nearly ready at Stop. Then one quick text-only AI call writes the message in the chosen mode (বাংলা/EN/VI, spoken instructions). If streaming fails or gives nothing, the whole recording is sent the current way, so no words are lost.
  - Small wins: open the connection as soon as the mic starts; the main call returns only the message (the Bangla meaning for the preview is no longer written in the same call); a hard limit on the total wait instead of waiting 20 s on the backup model; trim silence; use the speech-tuned mic source.
  - Built in v0.6.6 and tested by the user (2026-12-17): live path about 1.7 s after Stop (model gemini-transcribe-live-1). In v0.6.7 each text-call try waits at most 5 s (was 10 s), then retries, because Gemini sometimes hangs on one call.
  - Voxa itself turned streaming off by default once because of repeated text, so NexBoard must remove repeats and keep the fallback.
  - Do not copy Voxa's code (it has no licence); write NexBoard's own from Google's Live API docs.

**Mic button and voice modes**
- The user speaks Bangla or English.
- A small mode button next to the mic: **বাংলা / EN / VI**. It starts on বাংলা and remembers the last choice.
  - বাংলা: clean, punctuated Bangla text.
  - EN: a polished English message.
  - VI: a short Vietnamese message (see below).
- A spoken instruction at the start ("ইংলিশে লেখো", "write this in Vietnamese"…) overrides the button for that message, and the instruction itself is not written into the text. The user accepts the small risk of mistakes and will correct them.
- With no instruction, the button's mode is used (বাংলা by default).
- Record, the AI returns the message, insert with commitText.
- Request RECORD_AUDIO from the settings activity, because an IME cannot show the permission dialog.

**Vietnamese (extra care)**
- The user writes to Vietnamese clients only now and then, and only short messages. The prompt must keep the meaning exact and simple.
- Before inserting, show a preview: the Vietnamese text on top, and under it a **Vietnamese → English** back-translation, so the user can check the meaning. Then an Insert button, or speak again.
- Changed 2026-12-17: the back-translation is done by the AI (the same AI key), not by Google Cloud Translation. Google Cloud needs a card and billing (about $30), which the user does not want. Remove the Google Translate key field and the Google Translate code.
- The back-translation must be a separate, literal translation of the Vietnamese text only, so it shows what the text really says.
- This check applies only to Vietnamese (voice VI mode and AI ✨ Translate to VI). Not for English or Bangla.
- Do not use the unofficial key-less translate endpoint.

**AI ✨ button**
- Refine the selection, or the text before the cursor: Fix / Professional / Casual / Short / Translate EN·BN·VI.

**Listen mode**
- In a chat, the user turns it on and plays a client's voice message through the speaker. The keyboard records through the mic.
- First version: the user taps Stop, then the AI shows the transcript plus its Bangla meaning. Live word-by-word transcription is not in the first version.

## Extras (decided)
- **Undo / Redo**: yes, including undo after an AI or voice insert.
- **Delete all**: yes, a button that clears the whole field. It can be undone with Undo.
- Quick replies: no.
- "Explain in Bangla" on clipboard cards: no.
- Automatic incognito mode: no.
- Settings backup: yes, as part of Backup and sync.

## Phases (each one usable on its own)
1. Project setup and English keyboard: number row, shift/caps, symbols, long-press popups, key preview, backspace repeat, space cursor, language switch, default theme, height setting.
2. Bangla Probhat with its shift and symbols pages, and the numpad.
3. Toolbar: text-edit pad (with Undo, Redo, Delete all), clipboard history, emoji with search.
4. Voice and AI ported from VoiceQuill: swappable AI provider, mic with the বাংলা/EN/VI mode button and spoken instructions, Vietnamese preview (back-translation by the AI), AI ✨ refine, Listen mode, the keys settings with encryption.
5. Suggestions: word lists and learning.
6. GIF and more themes. (One-handed mode dropped.)
7. **Last of all**, only after everything else works well: sync (built in v0.7.4 through a Google Drive file, no server), plus the Work profile / Secure Folder check (still open).

Order changed on 2026-12-17: sync used to be phase 6, now it is the very last phase.

## Still to check while building (not questions for the user)
- Whether the Work profile and Secure Folder use the Personal keyboard (test on the phone).
- The cause of VoiceQuill's English-only output.
- Word-list sources and their licences.
- GIF provider terms (phase 7).
