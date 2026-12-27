# Fiszki — design

Fiszki is a personal Android flashcard app for learning **Polish** from **French**. Learner-facing
content is French and Polish only (never English), and the whole UI is in French. It is a personal
project: no company branding, nothing published.

## Goals

- Study Polish vocabulary at B1+ level with spaced repetition (FSRS-6).
- Start each word in the easy direction (PL → FR) and hand it over to the hard one (FR → PL) once it is known.
- Nouns in the nominative singular with their gender; verbs as imperfective / perfective pairs.
- Grow the collection by hand, from a bundled starter deck, and with an LLM (OpenRouter or any OpenAI-compatible API).
- Never store the same word twice: one duplicate checker everywhere.
- Hear the Polish (Android TTS), when a Polish voice exists; never crash when it doesn't.

## Stack

| Concern | Choice |
|---|---|
| Language / UI | Kotlin, Jetpack Compose, Material 3, **dark theme only** (navy surfaces, Polish-red accent) |
| Storage | Room (SQLite, KSP) for the collection, DataStore for settings, Android Keystore AES-GCM for the API key |
| Network / JSON | OkHttp, kotlinx.serialization |
| Navigation | Navigation Compose with type-safe `@Serializable` routes |
| DI | Manual: `AppContainer` in `FiszkiApplication` |
| SDK | minSdk 26, target/compile 35, JDK 17 |
| Tests | `:core` JUnit 5 + kotlin.test; `:app` JUnit 4 + Robolectric + room-testing + MockWebServer |

Versions are pinned in `gradle/libs.versions.toml`. compileSdk 35 caps the AndroidX versions
(newer releases require compileSdk 36), which is why Compose BOM 2025.06.01, core-ktx 1.16, activity 1.10,
lifecycle 2.9.1 and navigation 2.9.0 are used.

## Architecture (ports and adapters)

`:core` is a pure Kotlin/JVM module: domain model, ports, and all the logic (FSRS, handover, daily queue,
duplicates, seeding, backup, stats). It knows nothing about Android. `:app` implements the ports with
Room, DataStore, OkHttp and TextToSpeech, and holds the Compose UI.

```mermaid
flowchart LR
    subgraph app[":app (Android)"]
        UI["Compose screens<br/>ui/home, ui/study, ui/words, ui/wordedit,<br/>ui/decks, ui/generate, ui/duplicates,<br/>ui/stats, ui/settings"]
        VM[ViewModels]
        AC[AppContainer]
        DATA["data/ — Room DAOs, DataStore,<br/>Keystore key store"]
        AI["ai/ — OkHttp chat completions"]
        TTS["tts/ — Android TextToSpeech"]
    end
    subgraph core[":core (pure Kotlin)"]
        SVC["Services<br/>StudySession, WordService, ProposalImporter,<br/>DuplicateService, StarterDeckSeeder,<br/>BackupService, StatsCalculator"]
        LOGIC["Pure logic<br/>FsrsScheduler, HandoverPolicy,<br/>DailyQueueBuilder, DuplicateChecker,<br/>TextNormalizer, StudyDay"]
        PORTS["Ports<br/>WordRepository, DeckRepository, CardRepository,<br/>ReviewLogRepository, SettingsRepository,<br/>DuplicateDismissalRepository, TransactionRunner,<br/>Clock, AiAssistant, Speaker"]
        MODEL[Model]
    end
    UI --> VM --> SVC
    VM --> PORTS
    AC --> SVC
    SVC --> LOGIC
    SVC --> PORTS
    LOGIC --> MODEL
    DATA -. implements .-> PORTS
    AI -. implements .-> PORTS
    TTS -. implements .-> PORTS
    AC --> DATA & AI & TTS
```

Each area builds its adapters in its own module class (`data/DataModule`, `ai/AiModule`,
`tts/TtsModule`); `AppContainer` only wires ports into the `:core` services.

## Data model

```mermaid
erDiagram
    WORD ||--o{ WORD_DECK : "belongs to"
    DECK ||--o{ WORD_DECK : contains
    WORD ||--|{ CARD : "has 2 (PL_FR, FR_PL)"
    CARD ||--o{ REVIEW_LOG : "rated in"
    WORD ||--o{ DUPLICATE_DISMISSAL : "dismissed pair"

    WORD {
        long id PK
        string pl "imperfective for verbs"
        string fr
        enum kind "NOUN VERB ADJ PHRASE OTHER"
        enum gender "M F N, nouns only"
        string plPerfective "verbs only, nullable"
        string examplePl
        string exampleFr
        string note
        enum source "BUILTIN USER AI"
        string builtinKey "starter words only"
        long createdAt
        long updatedAt
    }
    DECK {
        long id PK
        string name
        bool builtin
        string builtinKey "starter deck id"
        long createdAt
    }
    WORD_DECK {
        long wordId FK
        long deckId FK
    }
    CARD {
        long id PK
        long wordId FK
        enum direction "PL_FR FR_PL"
        enum status "LOCKED ACTIVE RETIRED"
        enum state "NEW LEARNING REVIEW RELEARNING"
        int step
        double stability
        double difficulty
        long due
        long lastReview
        int reps
        int lapses
        int scheduledDays
        bool activatedByHandover
    }
    REVIEW_LOG {
        long id PK
        long cardId FK
        int rating "1..4"
        long reviewedAt
        int elapsedDays
        int scheduledDays
        enum stateBefore
        double stabilityAfter
        double difficultyAfter
        long durationMs
    }
    DUPLICATE_DISMISSAL {
        long lowWordId
        long highWordId
    }
```

- Words and decks are many-to-many. Deleting a deck deletes its memberships only; a word left in no
  deck appears under the virtual group **« Sans paquet »**.
- Each word has exactly two cards, one per direction, unique on `(wordId, direction)`.
- Deleting a word deletes its cards, their logs, its memberships and its dismissals.
- All times are epoch milliseconds (UTC); the study day starts at **04:00 local time**.

### Presentation rules

- Nouns: nominative singular, gender chip **m. / f. / n.**
- Verbs: PL → FR prompt « robić / zrobić » → answer « faire ». FR → PL prompt « faire » with the hint
  « (imperfectif / perfectif) » → answer both forms.

## Direction handover

```mermaid
stateDiagram-v2
    state "PL_FR ACTIVE · FR_PL LOCKED" as Start
    state "PL_FR RETIRED · FR_PL ACTIVE" as Handed
    state "PL_FR ACTIVE · FR_PL ACTIVE" as Both

    [*] --> Start: word added
    Start --> Handed: PL_FR review schedules ≥ handoverDays<br/>(FR_PL becomes NEW, due now,<br/>outside the daily new limit)
    Handed --> Both: FR_PL in REVIEW rated Encore<br/>(PL_FR reactivated, due now,<br/>FSRS memory kept)
    Both --> Handed: PL_FR review schedules ≥ handoverDays<br/>(PL_FR retired again)
```

`handoverDays` defaults to 7. The rule compares the interval the review just set (`due − now`).
FR_PL cards unlocked by the handover carry `activatedByHandover = true` so they never count toward
`newPerDay`.

## Scheduling: FSRS-6

`FsrsScheduler` implements FSRS-6 from the published formulas and behaves like **py-fsrs 6.x
`Scheduler`** with its defaults:

- 21 default weights `0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796, 1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542`
- desired retention 0.90 (setting), learning steps 1 min / 10 min, relearning step 10 min, maximum interval 36 500 days
- fuzz **disabled** (deterministic; a flag exists but tests keep it off)

Tests compare against fixtures generated by running py-fsrs (throwaway venv in `/tmp`, fixture JSON
committed). Our `NEW` state is py-fsrs's fresh `Learning` card at step 0 with no stability.

### Daily queue

The user picks one or more decks (chips, including « Tous »). The queue is built by the pure
`DailyQueueBuilder` from the ACTIVE cards of words in **any** selected deck, each card once:

```mermaid
flowchart TD
    A[ACTIVE cards of words in any selected deck] --> B[dedupe by card id]
    B --> C["1. LEARNING / RELEARNING due now, by due"]
    B --> D["2. REVIEW due now, by due<br/>≤ reviewCap − reviews done today"]
    B --> E["3. handover-born NEW cards (no limit)"]
    B --> F["4. NEW cards by due, ties in a fixed mixed order of words<br/>≤ newPerDay − new introduced today"]
    B --> G["5. (RE)LEARNING due within the 1 min learn-ahead<br/>only when nothing else is left"]
    C & D & E & F & G --> Q[queue]
```

Review cards come only once due: FSRS (like py-fsrs) counts elapsed time in whole 24 h periods, so
a 1-day card shown a few hours early would get a same-day update and stay at 1 day. A review due
later in the study day is announced as the next due time instead. New cards that share a due time
(the starter deck, an AI batch) are mixed by a hash of the word id, so « Tous » does not serve one
theme at a time.

Settings: `newPerDay` 15 (global per study day, not per deck), `reviewCap` 200, `desiredRetention`
0.90, `handoverDays` 7, `autoPlayAudio` on.

### Study session

`StudySession` writes every rating at once (card(s) + review log in one transaction) and rebuilds
the queue from the store before each card, so a configuration change or process death never loses a rating. The
undo history is in memory; the screen keeps the last entry
in its saved state and in a per-process memory, and hands it back after a process death or a new
visit while its log is still the card's latest and its cards are exactly as that rating left them
(a backup merge or a Doublons merge since would otherwise be overwritten). The per-process memory is
offered only to a session over the same deck selection, so « Annuler » never rolls back a card the
screen cannot show. Undo restores the touched cards and deletes the log.

```mermaid
sequenceDiagram
    participant UI as Révision screen
    participant S as StudySession
    participant F as FsrsScheduler
    participant H as HandoverPolicy
    participant R as Repositories (one transaction)
    UI->>S: next()
    S->>R: active cards (selection), today counts
    S-->>UI: card + interval preview for the 4 buttons
    UI->>S: rate(card, Bien, durationMs)
    S->>F: review(card, rating, now)
    S->>H: apply(review, sibling, handoverDays)
    S->>R: update card(s), insert ReviewLog
    S-->>UI: outcome (handover event?)
```

## Duplicate detection

One `DuplicateChecker` in `:core` is used everywhere: manual add/edit, AI proposals, starter-deck
seeding and backup import.

- `normalize(s)`: Unicode NFC, lowercase (Polish locale), trim, collapse whitespace, strip surrounding punctuation.
- **Exact**: a normalized Polish form of the new word (pl, and plPerfective for verbs) equals a normalized
  Polish form of an existing word.
- **Near** (when not exact): Polish forms equal once diacritics are stripped (ą→a, ć→c, ę→e, ł→l, ń→n,
  ó→o, ś→s, ź→z, ż→z), **or** same French meaning (normalized, ignoring the articles le / la / l' / les /
  un / une and a leading « se » / « s' »). A gloss also counts by each of its meanings: it is split on
  « , », « ; » and « / » with parenthesised qualifiers dropped, so « parler » matches « dire, parler »
  and « le dîner » matches « le dîner (repas du soir) ».

```mermaid
flowchart TD
    N[new or edited word] --> X{exact match?}
    X -- yes --> W{where from?}
    W -- manual --> B["blocked: show existing word<br/>« Ouvrir » · « Ajouter à ce paquet »"]
    W -- AI / import --> HID["hidden, counted as « déjà présents »"]
    W -- starter deck --> ATT[existing word joins the starter decks]
    X -- no --> NR{near match?}
    NR -- yes --> WARN["« Doublon possible ? » with candidates<br/>save allowed · AI list flags it"]
    NR -- no --> SAVE[save]
    WARN --> SAVE
```

The **Doublons** screen lists suspected pairs across the collection (exact first). **Merge** keeps the
word whose cards have the higher total stability, unions the decks, keeps the best card per direction,
moves the review logs, and deletes the other word. **Ignorer** stores the pair so it does not come back.

## Starter deck

`app/src/main/assets/starter_deck.json`:

```json
{"version": 1,
 "decks": [{"id": "travail", "name": "Travail & bureau"}],
 "words": [{"key": "robić", "pl": "robić", "fr": "faire", "kind": "VERB", "gender": null,
            "plPerfective": "zrobić", "examplePl": "…", "exampleFr": "…", "note": null,
            "decks": ["travail"]}]}
```

B1+ level (asset version 5): 519 words across 11 themed decks, 150 of them verb aspect pairs, 26 words in two or more decks.
The source of truth is `content/decks/<deck>.json` (one file per deck, no keys); run
`python3 -I scripts/build_starter_deck.py` after editing it. The script normalizes with the same rules as
`TextNormalizer`, merges a word found in several deck files into one entry listing all its decks (the
seeder would otherwise drop the second copy as an exact duplicate), reports near duplicates, and writes
the asset. `--check` fails when the asset is stale. `lek` / `lęk` is the one near-duplicate pair left
on purpose; it shows in Doublons until dismissed.
`StarterDeckSeeder` runs on first launch and whenever `version` increases: it creates missing decks by
key, inserts words whose key is missing (source BUILTIN), never touches existing words or progress, and
runs every word through the `DuplicateChecker` (an exact duplicate of a user word just joins the decks).

## AI (OpenAI-compatible chat completions)

Default provider OpenRouter. Settings: base URL (`https://openrouter.ai/api/v1`), API key (Keystore
AES-GCM, masked, never logged, never exported), model id (`anthropic/claude-sonnet-4.5`), and
« Tester la connexion ».

`POST {baseUrl}/chat/completions` with `Authorization: Bearer`, the optional OpenRouter headers
`HTTP-Referer` / `X-Title`, `response_format: json_object` when supported, tolerant JSON extraction
(code fences stripped), timeouts, and one French message per `AiError` (no key, 401, 429, model not
found, network, timeout, server error, bad JSON).

1. **Générer des cartes**: topic + target deck + count (15) → proposals (pl, fr, kind, gender, plPerfective,
   examples). Prompt: B1+, nouns nominative singular, verbs as aspect pairs, French translations.
   Exact duplicates hidden, near ones flagged; the user ticks, edits and saves.
2. **Exemple IA**: one short Polish sentence + French translation for a word; preview, accept to save.
3. **Aide-mémoire**: a button on the revealed side of every card asks for a short French explanation,
   mnemonic and confusable words for that card, in its direction, in a bottom sheet; the card can still be
   rated afterwards, and the help can be appended to the word's note.

## Audio

Android TextToSpeech, `pl-PL`, initialised lazily. With no engine or no Polish voice the speaker buttons
are hidden and Réglages shows one line with a button that opens `ACTION_INSTALL_TTS_DATA`. It never
crashes. With `autoPlayAudio`, the Polish side plays when a PL → FR card is shown and when an FR → PL
card is revealed; a replay button is always there when audio works.

## Screens

| Screen | Content |
|---|---|
| **Accueil** | due / new counts for today, deck chips (multi-select, « Tous »), « Réviser », streak and today's stats |
| **Révision** | card front, tap or « Afficher » to reveal, Encore / Difficile / Bien / Facile with the next interval, progress, undo, « Aide-mémoire » on the revealed side |
| **Mots** | diacritic-insensitive search over pl / fr, deck filter, list, add / edit / delete |
| **Ajouter / Modifier un mot** | kind-dependent fields, deck membership, live duplicate feedback, « Exemple IA » |
| **Paquets** | create / rename / delete decks |
| **Générer** | AI card generation |
| **Doublons** | suspected pairs, merge or dismiss |
| **Statistiques** | reviews per day (30 days), known words, cards by state, retention |
| **Réglages** | study settings, AI settings, TTS status, export / import JSON backup (Storage Access Framework) |

Bottom navigation: Accueil, Mots, Stats, Réglages; other screens are pushed on top.

## Backup

Export writes the full collection as JSON (`BackupFile`): words, decks, memberships, cards, review
logs, dismissed pairs and settings, AI model and address included (never the API key). Import either
**replaces** the collection or **merges** into it (decks matched by key then name, words through the
`DuplicateChecker`). Replace restores the API address only when no key is stored or it names the
same host, so a file cannot send the stored key elsewhere. Merge keeps, for a word already present,
the file's notes, example and edits, the card with more memory per direction, and the file's logs.

## Quality bar

- `./gradlew assembleDebug` builds; `./gradlew test` passes.
- No crashes on the emulator; sensible empty states; touch targets ≥ 48 dp.
- Portrait only (every activity is locked to portrait). Process death and configuration changes (font size, locale) during a review never lose a recorded rating.
- Comments only for a non-obvious why.

## Repository layout

```
core/src/main/kotlin/pl/fiszki/core/
  model/        Word, Deck, Card, ReviewLog, Settings, enums
  ports/        repositories, Clock, TransactionRunner, AiAssistant, Speaker
  fsrs/         FsrsParameters, FsrsScheduler
  study/        HandoverPolicy, DailyQueueBuilder, StudySession
  duplicates/   TextNormalizer, DuplicateChecker, DuplicateService
  words/        WordService, ProposalImporter
  starter/      StarterDeck (JSON model), StarterDeckSeeder
  backup/       BackupModels, BackupService
  stats/        StatsCalculator
  time/         StudyDay (04:00 boundary)
core/src/testFixtures/   FixedClock and shared fakes
app/src/main/java/pl/fiszki/app/
  FiszkiApplication, AppContainer, MainActivity
  data/ ai/ tts/          adapters
  ui/theme/ ui/navigation/ ui/common/
  ui/<screen>/            one package per screen
app/src/main/res/values/strings_<area>.xml   French strings, one file per area
content/decks/*.json   starter deck source; scripts/build_starter_deck.py builds the asset
scripts/emulator.sh, scripts/shot.sh
```
