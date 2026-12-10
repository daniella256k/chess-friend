# chess-friend

Friend for Chess <3

A desktop chess tutor. You play (against Stockfish or both sides yourself), Stockfish analyses every position, and an LLM explains what happened: your last move, the current position, and the plan. Ask follow-up questions in the coach panel.

The LLM never has to read the board on its own. Each request carries a **brief** computed from the engine and the rules library: evals, win chances, move classification (best, inaccuracy, mistake, blunder), the engine's lines in SAN, material, attacked and undefended pieces, and ASCII boards of the last few positions. The model explains those facts instead of inventing its own. Every coach message has a "Show what the coach saw" toggle with the exact brief.

## Run

Requires JDK 21 (Gradle picks it up through the toolchain).

```powershell
.\gradlew.bat :app:run
```

Then:

1. **Stockfish.** Download it from https://stockfishchess.org/download/ and put `stockfish*.exe` in `%USERPROFILE%\.chess-friend\engines\`, or set its path in Settings, Engine tab. The app also finds `stockfish.exe` on PATH.
2. **LLM.** In Settings, Provider tab: choose OpenRouter, OpenAI or Custom (any OpenAI-compatible server), enter the API key, and pick a model (Browse models lists what the provider offers).

## Configuration

Everything lives in `~/.chess-friend/` (`C:\Users\<you>\.chess-friend\` on Windows; override with `CHESS_FRIEND_HOME` or `-Dchessfriend.home=...`).

Why not `%APPDATA%`: Windows gives packaged apps, and anything they launch (such as a terminal inside them), a private redirected copy of AppData. Runs started from different places would then see different files. A config left in `%APPDATA%\chess-friend` by an earlier version is copied over on first start.

| File | What |
| --- | --- |
| `settings.json` | All tunables, with defaults for everything. Hand-editable; unknown fields are ignored, missing ones take defaults, out-of-range numbers are clamped. A corrupt file is copied aside, not lost. |
| `api-keys.json` | API keys, encrypted with Windows DPAPI. `settings.json` holds them blank. Enter a key as `${env:OPENROUTER_API_KEY}` to read it from the environment instead. |
| `prompts/system/*.md` | Coach personas (system prompts). Pick one in the coach header. Add a file to add a persona. Ships with `coach`, `terse-gm` and `socratic`. |
| `prompts/move-review.md`, `position-review.md`, `question.md` | The user-message templates. Placeholders: `{{brief}}`, `{{move}}`, `{{question}}`, `{{player}}`. Text inside `<brief>...</brief>` is dropped from the chat history on later turns, so old positions don't pile up. |
| `engines/` | Drop a Stockfish binary here. |

Prompt files are copied out on first run and never overwritten after that. Delete one to get the default back.

Request options (temperature, max tokens, reasoning effort) are only sent when switched on, so each model's defaults apply otherwise. If a server rejects one of them with a 400, the request is retried without it and the app remembers that for the session (the same approach as red-ledger).

## Layout

Gradle multi-module, Kotlin/JVM. Dependencies only point downward:

```
app      Compose Desktop UI, AppController (state holder)
config   settings.json, encrypted keys, prompt files      -> coach
coach    brief builder, prompt templates, chat session    -> analysis, llm
analysis evals, win%, move classes, threats, SAN lines    -> engine
engine   UCI engine process (Stockfish), parser           -> core
llm      OpenAI-compatible streaming client (OpenRouter, OpenAI, custom)
core     game, positions, moves (wraps chesslib)
```

- `core` is the only module that touches chesslib.
- `engine.ChessEngine` and `llm.LlmProvider` are interfaces; tests use fakes.
- Adding a provider means one entry in `llm.ProviderKind`.
- New teaching facts belong in `analysis` (deterministic), then get a line in `coach.BriefBuilder`.

```powershell
.\gradlew.bat test
```

```powershell
.\gradlew.bat :app:snapshot "-Pout=snapshot.png"
```

The second command renders the main screen headlessly to a PNG.

## License

Copyright (C) 2026 daniella256k

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later version. See `LICENSE`.

The mpchess piece set in `app/src/main/resources/pieces/mpchess` is by Maxime Chupin, also GPL-3.0-or-later, taken from Lichess. Stockfish, which the app runs as a separate program, is GPL-3.0 as well.
