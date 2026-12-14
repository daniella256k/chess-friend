<div align="center">

<img src="ui/src/commonMain/resources/pieces/mpchess/wP.svg" width="40" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/wN.svg" width="40" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/wB.svg" width="40" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/wR.svg" width="40" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/wQ.svg" width="40" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/wK.svg" width="40" alt=""><img src="ui/src/commonMain/resources/logo/logo.svg" width="40" alt="chess-friend logo">

# chess-friend

**A friend for chess <3**

*A chess tutor for desktop and Android that plays with you, watches every move, and explains in plain language.*

<img src="docs/screenshot.png" width="77%" alt="chess-friend on desktop: a Queen's Indian game on the board, the move list, and the coach explaining the last two moves"> <img src="docs/screenshot-phone.png" width="20.7%" alt="The same game in the Android app, with the coach's review under the board">

<sub>On the board: Sämisch – Nimzowitsch, Copenhagen 1923.</sub>

</div>

---

## ♟ What it does

You play a game, against Stockfish, against Maia or both sides yourself. After each move:

- **Stockfish** analyses the position.
- **Your coach** (an LLM) explains your last move, the current position, and the plan.
- **You** can ask follow-up questions in the coach panel.

### 🤝 Pick your opponent

| | |
| --- | --- |
| **Stockfish** | The classic engine, held back to the Elo you choose (1320 to 3190). |
| **Maia** | A neural network trained on human games. It plays the moves a person of the chosen Elo (600 to 2600) would likely play, mistakes included. Built into the app. |
| **Free Play** | You move both sides. |

Evaluations, move marks and engine lines always come from Stockfish, whoever you play.

### ⏪ Step through any game

The arrows by the move list step back and forward without undoing anything, and so do the ← and → keys on desktop. Click or tap a move to jump straight to it. **Paste PGN** loads any game to replay, and **Copy PGN** copies yours with the opponent, its Elo and the date. A pasted game keeps its players, ratings and result, so the coach knows who played and how it ended, also when someone resigned or ran out of time. Choose **Play On** (or **Undo**) to carry on from there. While you look back, the coach's reviews and answers are about the position on screen.

### 🎬 Review the whole game

After a game, or at any point in one, pick **Review Game** from the ⋯ menu in the chat box (or under **More** on a phone). Stockfish finds the moments that decided it, and the coach tells its story around them:

- **The story**, then a chapter for each key moment, then what to take away.
- **The board follows along.** Press **Play** to watch the game again; it stops at each moment, with arrows for the move played and the better one.
- **Show** plays the better line on the board, so you can see where it leads.
- **The graph** shows your win chance through the game. Tap or drag on it to go anywhere.
- **Ask** about any moment while you're there.

The review is kept in the chat, so you can open it again later. Without a model set up, you still get the moments, the graph and the replay.

### 🔍 No guessing at the board

The LLM never has to read the board on its own. Each request carries a **brief** worked out by the engine and the rules library:

| | |
| --- | --- |
| 📈 | Evaluations and win chances |
| 🏷️ | Move class: best, inaccuracy, mistake, blunder |
| 🧭 | The engine's best lines, in SAN |
| ⚖️ | Material, plus attacked and undefended pieces |
| 🗺️ | ASCII boards of the last few positions |

The coach explains those facts instead of inventing its own. Curious what it was told? Every coach message has a **Show Coach View** toggle with the exact brief.

---

## 🚀 Getting started

### 📥 Install

Get the file for your system from the [Releases page](https://github.com/daniella256k/chess-friend/releases):

| System | File | First launch |
| --- | --- | --- |
| **Windows** (64-bit) | `windows-x64.msi` | If SmartScreen appears: **More info → Run anyway**. |
| **macOS** (Apple Silicon) | `macos-arm64.dmg` | Drag the app to Applications and open it once. When macOS blocks it, go to **System Settings → Privacy & Security → Open Anyway**. |
| **Linux** (64-bit, Debian or Ubuntu) | `linux-x64.deb` | `sudo apt install ./Chess-Friend-*.deb`. Built for Ubuntu 24.04 and later. |
| **Linux** (others) | `linux-x64.tar.gz` | Unpack it and run `Chess-Friend/bin/Chess-Friend`. |
| **Android** 8.0+ (64-bit ARM) | `android-arm64.apk` | Open it on the phone and allow installs from that app when asked. |

The warnings appear because the desktop apps aren't signed with a paid certificate. `SHA256SUMS.txt` on the release lists each file's checksum.

Then [set up Stockfish and an LLM](#set-up).

### 🔧 Or run from source

**You'll need:** JDK 21 (Gradle finds it through the toolchain) and the Android SDK, since the shared UI module also builds for Android. Gradle finds the SDK through `ANDROID_HOME` or `sdk.dir` in `local.properties`; Android Studio sets one up.

```powershell
.\gradlew.bat :app:run
```

On macOS and Linux, use `./gradlew` instead of `.\gradlew.bat` throughout.

### Set up

1. **🐟 Stockfish.** The Android app includes it. On desktop, any of these works:
   - **macOS:** `brew install stockfish`
   - **Debian or Ubuntu:** `sudo apt install stockfish`
   - **Windows, or anywhere:** [download it](https://stockfishchess.org/download/) and put the `stockfish*` program in the `.chess-friend/engines` folder in your home folder (`%USERPROFILE%\.chess-friend\engines\` on Windows), or set its path in **Settings → Engine**.
2. **💬 An LLM.** In **Settings → Provider**, choose OpenRouter, OpenAI, or Custom (any OpenAI-compatible server). Enter your API key and pick a model; **Browse Models** lists what the provider offers.

That's it. Make a move and say hi to your coach.

If Stockfish ever crashes or stops responding, the app says so and shows a **Restart Engine** button.

---

## 🛠️ Configuration

Everything lives in **`~/.chess-friend/`** (on Windows, `C:\Users\<you>\.chess-friend\`).
Override it with the `CHESS_FRIEND_HOME` environment variable or `-Dchessfriend.home=...`.

| File | What it's for |
| --- | --- |
| `settings.json` | Every tunable, with defaults for everything. Safe to edit by hand: unknown fields are ignored, missing ones take defaults, and out-of-range numbers are clamped. A corrupt file is copied aside, never lost. |
| `api-keys.json` | API keys, encrypted with Windows DPAPI (`settings.json` keeps them blank). On macOS and Linux there is no such file: keys are saved **unencrypted** in `settings.json`, readable only by your user account. A key file that can't be decrypted is left alone until you enter a new key, then kept as a copy. To read a key from the environment, enter it as `${env:OPENROUTER_API_KEY}`. |
| `prompts/system/*.md` | Coach personas. Pick one in the coach header; write, edit, copy and delete them in the app under **Manage Coaches** (same menu), or add a file here. Ships with `coach` (for improving club players), `annotator` (short, annotation-style notes) and `beginner` (for newer players). |
| `prompts/*.md` | Message templates: `move-review`, `move-and-reply-review`, `batch-review`, `position-review`, `game-review`, `question`. |
| `engines/` | Drop a Stockfish binary here. |

### ✏️ Prompt templates

- **Placeholders:** `{{brief}}`, `{{player}}`, `{{move}}`, `{{reply}}`, `{{moves}}`, `{{question}}`. `game-review` also has `{{span}}` (what it covers) and `{{outline}}` (the headings the app splits the reply by, so keep it in).
- Text inside `<brief>...</brief>` is dropped from the chat history on later turns, so old positions don't pile up.
- Default prompt files you haven't edited are updated when the app updates; ones you've edited are left alone. **Delete one to get the default back**, or use Reset under Manage Coaches for a built-in coach.

### 🎛️ Request options

Temperature, max tokens and reasoning effort are only sent when you switch them on, so each model keeps its own defaults otherwise. If a server rejects one of them with a 400, the request is retried without it, and the app remembers that for the rest of the session.

<details>
<summary><b>Why not <code>%APPDATA%</code>?</b></summary>

<br>

Windows gives packaged apps, and anything they launch (like a terminal inside them), a private, redirected copy of AppData. Runs started from different places would then see different files. A config left in `%APPDATA%\chess-friend` by an earlier version is copied over on first start.

</details>

---

## 🧩 Under the hood

A Gradle multi-module Kotlin/JVM project. Dependencies only point downward:

```
module     what's inside                                    depends on
────────── ──────────────────────────────────────────────── ───────────────
app        desktop launcher: window, icon                    ui
androidApp Android launcher: activity, Keystore keys          ui
ui         Compose UI, AppController (state holder);       config, maia
           shared by desktop and Android
config     settings.json, encrypted keys, prompt files      coach
coach      brief builder, prompt templates, chat session    analysis, llm
analysis   evals, win %, move classes, threats, SAN lines   engine
engine     UCI engine process (Stockfish), parser           core
maia       the Maia-3 opponent (ONNX network), move picker   core
llm        OpenAI-compatible streaming client
core       game, positions, moves (wraps chesslib)
```

**House rules**

- `core` is the only module that touches chesslib.
- `ui` is shared with Android. Anything platform-specific (windows, clipboard, file pickers, SVG loading) goes through `ui/src/commonMain/.../ui/Platform.kt`, with versions in `desktopMain` and `androidMain`.
- Modules below `ui` stay plain Kotlin/JVM, compiled to Java 17 bytecode so Android can use them as they are.
- `engine.ChessEngine` and `llm.LlmProvider` are interfaces, so tests use fakes.
- Adding a provider means one entry in `llm.ProviderKind`.
- New teaching facts belong in `analysis` (deterministic), then get a line in `coach.BriefBuilder`.

**Run the tests**

```powershell
.\gradlew.bat test
```

**Build the Android app** (an APK in `androidApp/build/outputs/apk/debug/`)

```powershell
.\gradlew.bat :androidApp:assembleDebug
```

The build downloads the official Stockfish for Android and bundles it.
Every build, desktop too, also downloads the Maia network (21 MB, once) and checks it against a fixed checksum.
After changing the logo, regenerate the icons with `.\gradlew.bat :app:androidIcons :app:desktopIcons`.

**Build a desktop installer** (in `app/build/compose/binaries/main/`, with its own Java runtime). Each one only builds on its own system: `packageMsi` on Windows, `packageDmg` on macOS, `packageDeb` on Linux.

```powershell
.\gradlew.bat :app:packageMsi
```

**Render the main screen to a PNG** (headless)

```powershell
.\gradlew.bat :app:snapshot "-Pout=snapshot.png"
```

---

## 📦 Releasing

GitHub Actions builds every package ([`release.yml`](.github/workflows/release.yml)):

1. **Set the version** in `gradle.properties`: `chessfriend.version` (1.0.0 or higher, for macOS) and `chessfriend.versionCode`, which must go up by one with every release. Commit and push.
2. **Rehearse** (optional): on the **Actions** tab, pick **Release → Run workflow**. It builds everything without making a release.
3. **Tag it** with the same version: `git tag v1.0.0`, then `git push origin v1.0.0`.
4. **Try the files** from the draft on the Releases page, then publish it.

The Android build needs two repository secrets (**Settings → Secrets and variables → Actions**):

| Secret | Value |
| --- | --- |
| `CHESS_FRIEND_KEYSTORE_BASE64` | `release.jks` encoded as base64 |
| `CHESS_FRIEND_KEYSTORE_PASSWORD` | Its password |

This copies the first one to the clipboard:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\.chess-friend-keys\release.jks")) | Set-Clipboard
```

### The Android key, and building the APK yourself

Release APKs are signed with one key that lives outside the repo, in `~/.chess-friend-keys/`.
Every release must use the same key: phones refuse an update signed with any other.
**Back up `release.jks` and its password.** Losing either means no more updates for installed copies.

**Create the key** (once; `keytool` asks for a password, which becomes the key's password)

```powershell
keytool -genkeypair -keystore "$HOME\.chess-friend-keys\release.jks" -alias chess-friend -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Chess Friend"
```

**Give the build the password**, either for one session:

```powershell
$env:CHESS_FRIEND_KEYSTORE_PASSWORD = [Net.NetworkCredential]::new('', (Read-Host "Keystore password" -AsSecureString)).Password
```

or for good, as `keystore.password=...` in `~/.chess-friend-keys/signing.properties`.

**Build the signed APK** (in `androidApp/build/outputs/apk/release/`)

```powershell
.\gradlew.bat :androidApp:assembleRelease
```

Release builds are shrunk with R8 (rules in `androidApp/proguard-rules.pro`), which can break things that only show at runtime: try each release on a phone.
To test one on a phone that has a debug build, add `-Pchessfriend.debugSignedRelease`: it's then signed with the debug key and installs over it. Never publish that one.
Debug builds install as a separate app, **Chess Friend Dev** (`dev.chessfriend.debug`), next to the release.

## 📜 License

Copyright © 2026 daniella256k

chess-friend is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. See [`LICENSE`](LICENSE).

**Credits**

- The **mpchess** piece set (`ui/src/commonMain/resources/pieces/mpchess`) is by Maxime Chupin, GPL-3.0-or-later, via Lichess.
- **Stockfish**, which the app runs as a separate program, is GPL-3.0.
- **[Maia-3](https://github.com/CSSLab/maia3)** (5M), by the University of Toronto's CSSLab, is AGPL-3.0. The app includes it unchanged in [bqrio's ONNX conversion](https://huggingface.co/bqrio/maia3-onnx); its license is in `ui/src/commonMain/resources/licenses`.
- **[ONNX Runtime](https://github.com/microsoft/onnxruntime)**, which runs Maia, is MIT, © Microsoft Corporation.

<div align="center">
<br>
<img src="ui/src/commonMain/resources/pieces/mpchess/bK.svg" width="28" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/bQ.svg" width="28" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/bR.svg" width="28" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/bB.svg" width="28" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/bN.svg" width="28" alt=""><img src="ui/src/commonMain/resources/pieces/mpchess/bP.svg" width="28" alt="">
<br>
<sub>good luck, have fun~</sub>
</div>
