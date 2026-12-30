<p align="center">
  <img src="docs/hero.png" alt="NexBoard: a Bangla and English keyboard for Android" width="100%">
</p>

<p align="center">
  <a href="https://github.com/cybermusa/NexBoard-App/releases/latest/download/NexBoard.apk"><img src="https://img.shields.io/badge/Download-NexBoard.apk-C6F94F?style=for-the-badge&logo=android&logoColor=black" alt="Download NexBoard.apk"></a>
  &nbsp;
  <a href="https://github.com/cybermusa/NexBoard-App/releases/latest"><img src="https://img.shields.io/github/v/release/cybermusa/NexBoard-App?style=for-the-badge&label=Version&color=1B1B1F" alt="Latest version"></a>
  &nbsp;
  <img src="https://img.shields.io/badge/Android-10%2B-1B1B1F?style=for-the-badge" alt="Android 10+">
</p>

<p align="center">
  <b>NexBoard</b> is a fast, private Bangla and English keyboard for Android,<br>
  with voice typing, AI writing tools and a layout you can make your own.
</p>

---

## Why NexBoard

Many of us switch between Bangla and English all day. NexBoard keeps both in one keyboard, adds voice typing and writing help where you type, and keeps your data on your phone.

## Highlights

|  |  |
|---|---|
| **Bangla and English** | English, Bangla Probhat, and Avro-style phonetic typing (*ami* → *আমি*). |
| **Smart text** | Suggestions, next-word prediction, English autocorrect, Bangla spelling help and your own text shortcuts. |
| **Voice typing** | Dictate with your phone's speech recognition or with Google Gemini. |
| **AI writing tools** | Fix, rephrase (professional, casual, short) or translate text with your own Gemini API key. |
| **Everyday tools** | Emoji search, clipboard history, a text editing pad and a number pad. |
| **Your style** | 13 themes, from see-through glass that blends into any app to coloured glass, Material and Navy, optional number row, adjustable height and letter size. |
| **Backup and sync** | Save to a file or your Google Drive, with an optional password lock. |
| **Private** | No NexBoard server, no ads, no analytics. |

## A look inside

<p align="center">
  <img src="docs/screens.png" alt="NexBoard screens: English and Bangla keyboards, voice typing, toolbar menu, settings, and the Peacock, Lime, Gold and Frost themes" width="100%">
</p>

## Get started

1. **[Download NexBoard.apk](https://github.com/cybermusa/NexBoard-App/releases/latest/download/NexBoard.apk)** and open it to install. Allow installing from your browser if Android asks.
2. Open NexBoard and tap **Enable NexBoard**, then turn the keyboard on. Android shows its standard warning for any third-party keyboard.
3. Return to the app and tap **Switch to NexBoard**.
4. For AI features, add a Gemini API key from [Google AI Studio](https://aistudio.google.com/apikey) under **Voice & AI**.

## Updates

NexBoard checks this repository for new releases once a day and when you open its settings. When a new version is available, tap **Update** to download and install it.

## Privacy

- Learned words, shortcuts and clipboard history are stored on your phone. If you turn on backup or Google Drive sync, learned words and settings are included in that file.
- AI features send your text or recording to Google's Gemini API with your own key, only when you use them.
- Voice and AI are turned off in password fields.

Read the full [privacy notes](PRIVACY.md).

## For developers

<details>
<summary><b>Build from source</b></summary>

Requirements: Android SDK 35 and JDK 17.

```bash
git clone https://github.com/cybermusa/NexBoard-App.git
cd NexBoard-App
bash gradlew assembleDebug
```

A local build is signed with your own debug key, so Android will not install it over a released copy.
</details>

<details>
<summary><b>Publishing a new version</b></summary>

Every push to `master` builds the APK, signs it with the `SIGNING_KEY` repository secret and publishes release `v0.8.<run number>`. Add `[skip ci]` to the commit message for changes that should not create a release.
</details>

<details>
<summary><b>Project structure</b></summary>

| Package | What it does |
|---|---|
| `ime` | The keyboard service and text editing |
| `keyboard` | Layouts, themes, drawing and touch handling |
| `language` | English and Bangla input methods |
| `suggest` | Suggestions, autocorrect and shortcuts |
| `ai` | Voice typing and AI tools |
| `toolbar`, `panel` | Toolbar, emoji, clipboard and editing panels |
| `backup`, `update` | Backup, sync and in-app updates |
| `settings` | The settings app |

More detail: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)
</details>

<details>
<summary><b>Credits</b></summary>

- Fonts: [Google Sans](docs/licenses/GoogleSans-OFL.txt) (OFL) and Kalpurush (OFL, omicronlab.com)
- Word lists: [FrequencyWords](https://github.com/hermitdave/FrequencyWords) (CC BY-SA 4.0) and Wikipedia (CC BY-SA 3.0); modern English words from [wordfreq](https://github.com/rspeer/wordfreq) (CC BY-SA 4.0); English next words from [OpenSubtitles](https://www.opensubtitles.org) (via OPUS) and [Tatoeba](https://tatoeba.org) (CC BY 2.0 FR)
- Some icons: Google Material Icons (Apache 2.0)
</details>

---

<p align="center">
  <sub>NexBoard · your words, your phone</sub>
</p>
