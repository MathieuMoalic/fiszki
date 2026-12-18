# AGENTS.md

Instructions for coding agents working on Fiszki. Read this first, then `DESIGN.md` (how the app works and why) and `README.md` (features, build, install).

Fiszki is a personal Android flashcard app for a French speaker learning Polish (B1+). The owner uses it every day on their phone, so **their collection and review history are real data**: never ship a change that can lose them.

## Setup

- JDK 17, Android SDK at `$HOME/Library/Android/sdk` (`ANDROID_HOME`). Put `sdk.dir=...` in `local.properties`; it is gitignored.
- Emulator: AVD `fiszki` (Pixel 7, API 35, arm64). `scripts/emulator.sh` starts it headless if needed and waits for boot. `scripts/shot.sh <name>` saves a screenshot to `docs/screenshots/<name>.png`.
- To watch the emulator, mirror it read-only: `scrcpy -s emulator-5554 --no-control`.

## Commands

```
./gradlew assembleDebug
./gradlew test
./gradlew lint
./gradlew :core:test
./gradlew :app:testDebugUnitTest --tests '*SomeTest*'
python3 -I scripts/build_starter_deck.py
python3 -I scripts/build_starter_deck.py --check
```

`adb install -r app/build/outputs/apk/debug/app-debug.apk` installs on the emulator or a USB-connected phone.

## Definition of done

1. `./gradlew assembleDebug test lint` passes: no failing test, no new lint error.
2. New behaviour has tests. Logic goes in `:core` with JVM tests; screens get a Robolectric Compose test where practical.
3. You ran the change on the emulator, took screenshots of the affected screens and **looked at them** (dark theme, French text, nothing clipped), and `adb logcat -b crash` is empty.
4. Commits are small and say why. End each message with your `Co-Authored-By:` line.

## Architecture rules

- Two modules, ports and adapters. `:core` (`pl.fiszki.core`) is pure Kotlin: domain model, ports (interfaces in its own terms), all logic. It must not depend on Android, Room, OkHttp or kotlinx-coroutines-android. `:app` (`pl.fiszki.app`) implements the ports (Room, DataStore, OkHttp, Keystore, TextToSpeech) and holds the Compose UI.
- Dependency injection is manual: `AppContainer`, plus `data/DataModule.kt`, `ai/AiModule.kt`, `tts/TtsModule.kt`. No Hilt.
- ViewModels are created with `fiszkiViewModel { container, handle -> ... }` and keep in-progress state in `SavedStateHandle`. Android can kill the app mid-review, and the user must come back to the same card.
- Whole-collection work (search, sorting, duplicate index) runs off the main thread.

## Product rules (decided by the owner; don't change them without asking)

- **Dark theme only, portrait only.** No light scheme and no landscape layouts.
- **The UI is in French.** Each area has its own `res/values/strings_<area>.xml`. Use typographic apostrophes (`’`), `\u00A0` before `:` and inside `« »`, and `\u202F` before `? ! ;`. Polish text never gets those spaces (`Cześć!`).
- Learner content is Polish ↔ French, never English. Nouns in nominative singular with their gender; verbs as imperfective / perfective pairs (`pl` = imperfective, `plPerfective` = perfective).
- Scheduling is FSRS-6 and must keep matching py-fsrs: `core/src/test/resources/fsrs/py_fsrs_reference.json` holds reference runs. If you touch `FsrsScheduler`, regenerate new cases with py-fsrs (`pip install --index-url https://pypi.org/simple fsrs`) rather than editing expected values by hand.
- Direction handover (PL→FR, then FR→PL), the daily queue and duplicate rules are in `DESIGN.md`. Keep `DESIGN.md` up to date when behaviour changes.

## Data safety

- **Room schema changes need a migration.** Bump `FiszkiDatabase.VERSION`, add a `Migration`, commit the exported schema in `app/schemas/`, and add a migration test. Never use `fallbackToDestructiveMigration`.
- The backup format (`core/.../backup/`) must stay readable: old backup files must still import.
- **Starter deck:** edit `content/decks/*.json` (the source of truth), run `scripts/build_starter_deck.py`, and bump its `VERSION` so existing installs pick the change up. The seeder never brings back words the user deleted or merged, and never overwrites words they edited.
- Releases: bump `versionCode` and `versionName` in `app/build.gradle.kts`. The phone only accepts an update signed with the same key as the installed app.

## Secrets

- Never commit an API key, token or keystore. The app stores the user's AI key encrypted with the Android Keystore; it is never logged and never written to a backup.
- The live AI test (`LiveAiGatewayTest`) only runs when `FISZKI_LIVE_KEY` and `FISZKI_LIVE_BASE_URL` are set in the environment. Don't hard-code a provider URL or key in tests.

## Working from user feedback

The owner reports problems from the app: **Réglages → Retours → Envoyer un retour** opens a pre-filled GitHub issue on https://github.com/MathieuMoalic/fiszki/issues. The title starts with the kind:

- `[Contenu]`: a wrong starter-deck word (translation, gender, aspect pair, example). Fix it in `content/decks/`, rebuild the asset and bump its version.
- `[Bug]`: something broken. Write a failing test first if you can, then fix it.
- `[Idée]`: a feature request. If it touches a product rule above, propose a plan to the owner before coding.

The body ends with a table of the app version, Android version, device and date.

The owner hands you issues: a link, a number or pasted text. Don't assume you have GitHub credentials. When a public issue page is enough, you can read it with `curl -s https://api.github.com/repos/MathieuMoalic/fiszki/issues/<n>`. Reference the issue in the commit (`Fixes #<n>`) so GitHub closes it when the owner merges. The owner reviews and pushes; don't push yourself.
