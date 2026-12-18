package pl.fiszki.core.backup

import pl.fiszki.core.duplicates.DuplicateChecker
import pl.fiszki.core.duplicates.MergePlanner
import pl.fiszki.core.duplicates.WordPair
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Rating
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.DuplicateDismissalRepository
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository
import pl.fiszki.core.starter.StarterDeckSeeder
import pl.fiszki.core.words.WordSanitizer

enum class ImportMode {
    /**
     * Wipe the collection and restore the file as is (ids kept). Study settings and the AI model are
     * restored too; the home deck selection goes back to "Tous" (the file's deck ids name other
     * decks). The API key is never in a file, and the stored key only follows the file's API address
     * when it names the same host (or no key is stored), so a file cannot send the key elsewhere.
     */
    REPLACE,
    /**
     * Add to the collection: decks matched by builtinKey then by name; words go through the
     * DuplicateChecker. An EXACT duplicate keeps the existing word, joins the file's decks, takes the
     * file's notes, example and edits ([mergeWordFields]) and, per direction, the file's card when it
     * holds more memory (the Doublons rule); the file's review logs join the surviving card either
     * way. New words come with their cards and logs (ids remapped). Dismissed pairs follow their
     * words. Settings are left alone.
     */
    MERGE,
}

class BackupService(
    private val words: WordRepository,
    private val decks: DeckRepository,
    private val cards: CardRepository,
    private val logs: ReviewLogRepository,
    private val dismissals: DuplicateDismissalRepository,
    private val settings: SettingsRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    suspend fun export(): BackupFile {
        val study = settings.getStudySettings()
        val ai = settings.getAiSettings()
        return BackupFile(
            exportedAt = clock.nowMillis(),
            settings = BackupSettings(
                newPerDay = study.newPerDay,
                reviewCap = study.reviewCap,
                desiredRetention = study.desiredRetention,
                handoverDays = study.handoverDays,
                autoPlayAudio = study.autoPlayAudio,
                dayStartHour = study.dayStartHour,
                aiBaseUrl = ai.baseUrl,
                aiModel = ai.model,
            ),
            decks = decks.getDecks().sortedBy { it.id }.map { it.toBackup() },
            words = words.getAllWords().sortedBy { it.id }.map { it.toBackup() },
            memberships = words.getAllMemberships().sortedWith(compareBy({ it.first }, { it.second }))
                .map { BackupMembership(wordId = it.first, deckId = it.second) },
            cards = cards.getAllCards().sortedBy { it.id }.map { it.toBackup() },
            reviewLogs = logs.getAll().sortedBy { it.id }.map { it.toBackup() },
            dismissedDuplicates = dismissals.getDismissed().sortedWith(compareBy({ it.lowId }, { it.highId }))
                .map { BackupWordPair(it.lowId, it.highId) },
            seededStarterVersion = settings.getSeededStarterVersion(),
            seededStarterKeys = settings.getSeededStarterKeys().sorted(),
        )
    }

    /**
     * Validates [file] (format name and version, ids and references) before touching anything; one
     * transaction.
     *
     * @throws BackupFormatException when the file is not a Fiszki backup or is inconsistent.
     */
    suspend fun import(file: BackupFile, mode: ImportMode): ImportResult {
        validate(file)
        return when (mode) {
            ImportMode.REPLACE -> replace(file)
            ImportMode.MERGE -> transactions.inTransaction { merge(file) }
        }
    }

    private suspend fun replace(file: BackupFile): ImportResult {
        val result = transactions.inTransaction {
            dismissals.deleteAll()
            logs.deleteAll()
            cards.deleteAll()
            words.deleteAll()
            decks.deleteAll()
            file.decks.forEach { decks.insert(it.toModel()) }
            file.words.forEach { words.insert(it.toModel()) }
            file.memberships.groupBy({ it.wordId }, { it.deckId }).forEach { (wordId, deckIds) ->
                words.setDecks(wordId, deckIds.toSet())
            }
            cards.insert(file.cards.map { it.toModel() })
            val missing = missingCards(file)
            if (missing.isNotEmpty()) cards.insert(missing)
            logs.insert(file.reviewLogs.map { it.toModel() })
            file.dismissedDuplicates.forEach { dismissals.dismiss(WordPair.of(it.lowId, it.highId)) }
            ImportResult(
                decksAdded = file.decks.size,
                wordsAdded = file.words.size,
                wordsAlreadyPresent = 0,
                cardsAdded = file.cards.size + missing.size,
                reviewLogsAdded = file.reviewLogs.size,
            )
        }
        val s = file.settings
        settings.updateStudySettings { current ->
            current.copy(
                newPerDay = s.newPerDay.coerceIn(StudySettings.NEW_PER_DAY_RANGE),
                reviewCap = s.reviewCap.coerceIn(StudySettings.REVIEW_CAP_RANGE),
                desiredRetention = s.desiredRetention.coerceIn(StudySettings.DESIRED_RETENTION_RANGE),
                handoverDays = s.handoverDays.coerceIn(StudySettings.HANDOVER_DAYS_RANGE),
                autoPlayAudio = s.autoPlayAudio,
                dayStartHour = s.dayStartHour.coerceIn(0, 23),
            )
        }
        val aiBaseUrlKept = restoreAiSettings(s)
        settings.setDeckSelection(DeckSelection.All)
        settings.setSeededStarterKeys(file.seededStarterKeys?.toSet() ?: starterKeysOf(file))
        settings.setSeededStarterVersion(file.seededStarterVersion)
        return result.copy(aiBaseUrlKept = aiBaseUrlKept)
    }

    /** @return true when the file's API address was not taken because the stored key belongs to another host. */
    private suspend fun restoreAiSettings(s: BackupSettings): Boolean {
        val current = settings.getAiSettings()
        val model = s.aiModel?.trim()?.takeIf { it.isNotEmpty() } ?: current.model
        val fileUrl = s.aiBaseUrl?.trim()?.takeIf { it.isNotEmpty() }
        val takeUrl = fileUrl != null && (!current.hasApiKey || sameHost(fileUrl, current.baseUrl))
        val baseUrl = if (takeUrl) fileUrl!! else current.baseUrl
        if (baseUrl != current.baseUrl || model != current.model) settings.updateAiSettings(baseUrl, model)
        return fileUrl != null && !takeUrl && fileUrl != current.baseUrl
    }

    private fun sameHost(a: String, b: String): Boolean {
        fun host(url: String) = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull()
        val ha = host(a)
        return ha != null && ha == host(b)
    }

    /** For files written before the keys were exported: what the file still holds was seeded at some point. */
    private fun starterKeysOf(file: BackupFile): Set<String> =
        file.words.mapNotNullTo(HashSet()) { w -> w.builtinKey?.let(StarterDeckSeeder::wordKey) } +
            file.decks.mapNotNull { d -> d.builtinKey?.let(StarterDeckSeeder::deckKey) }

    /** A word without its two cards would never be studied; give it a fresh pair like a new word. */
    private fun missingCards(file: BackupFile): List<Card> {
        val have = file.cards.mapTo(HashSet()) { it.wordId to it.direction }
        val now = clock.nowMillis()
        return file.words.flatMap { w ->
            Card.newPair(w.id, now).filter { (w.id to it.direction) !in have }.map { card ->
                val sibling = file.cards.firstOrNull { it.wordId == w.id }
                if (card.direction == Direction.FR_PL && sibling != null && sibling.status != CardStatus.ACTIVE) {
                    card.copy(status = CardStatus.ACTIVE, activatedByHandover = true)
                } else {
                    card
                }
            }
        }
    }

    private suspend fun merge(file: BackupFile): ImportResult {
        val now = clock.nowMillis()
        var decksAdded = 0
        val deckMap = HashMap<Long, Long>()
        for (d in file.decks) {
            val existing = d.builtinKey?.let { decks.findByBuiltinKey(it) } ?: decks.findByName(d.name)
            deckMap[d.id] = existing?.id ?: decks.insert(d.toModel().copy(id = 0)).also { decksAdded++ }
        }
        val fileDecks = file.memberships.groupBy({ it.wordId }, { it.deckId })
        val existingWords = words.getAllWords()
        val existingBuiltinKeys = existingWords.mapNotNullTo(HashSet()) { it.builtinKey }
        val checker = DuplicateChecker(existingWords)
        val wordMap = HashMap<Long, Long>()
        val newWordIds = HashSet<Long>()
        var alreadyPresent = 0
        var fieldsMerged = 0
        val exactMatches = ArrayList<Pair<BackupWord, Long>>()
        for (w in file.words) {
            val model = w.toModel()
            val targetDecks = fileDecks[w.id].orEmpty().mapNotNullTo(LinkedHashSet()) { deckMap[it] }
            val exact = checker.check(model.toCandidate()).exact.firstOrNull()
            if (exact != null) {
                alreadyPresent++
                wordMap[w.id] = exact.existing.id
                exactMatches += w to exact.existing.id
                if (targetDecks.isNotEmpty()) words.addToDecks(exact.existing.id, targetDecks)
                val merged = mergeWordFields(exact.existing, model, now)
                if (merged != exact.existing) {
                    words.update(merged)
                    checker.add(merged)
                    fieldsMerged++
                }
                continue
            }
            // Two words with one builtinKey would confuse starter seeding; the key stays with the existing word.
            val key = model.builtinKey?.takeIf { it !in existingBuiltinKeys }
            val id = words.insert(model.copy(id = 0, builtinKey = key))
            key?.let { existingBuiltinKeys += it }
            words.setDecks(id, targetDecks)
            checker.add(model.copy(id = id))
            wordMap[w.id] = id
            newWordIds += w.id
        }
        val cardMap = HashMap<Long, Long>()
        val newCards = file.cards.filter { it.wordId in newWordIds }
        val newCardIds = cards.insert(newCards.map { it.toModel().copy(id = 0, wordId = wordMap.getValue(it.wordId)) })
        newCards.zip(newCardIds).forEach { (c, id) -> cardMap[c.id] = id }
        val missing = missingCards(file.copy(words = file.words.filter { it.id in newWordIds }))
            .map { it.copy(wordId = wordMap.getValue(it.wordId), due = now) }
        if (missing.isNotEmpty()) cards.insert(missing)
        val newLogs = file.reviewLogs.filter { it.cardId in cardMap }
            .map { it.toModel().copy(id = 0, cardId = cardMap.getValue(it.cardId)) }
        logs.insert(newLogs)
        val fileCardsByWord = file.cards.groupBy { it.wordId }
        val fileLogsByCard = file.reviewLogs.groupBy { it.cardId }
        var progressRestored = 0
        var progressLogs = 0
        for ((w, existingId) in exactMatches) {
            val combined = combineProgress(existingId, fileCardsByWord[w.id].orEmpty(), fileLogsByCard, now)
            if (combined.fileCardWon) progressRestored++
            progressLogs += combined.logsAdded
        }
        for (p in file.dismissedDuplicates) {
            val low = wordMap[p.lowId] ?: continue
            val high = wordMap[p.highId] ?: continue
            if (low != high) dismissals.dismiss(WordPair.of(low, high))
        }
        return ImportResult(
            decksAdded = decksAdded,
            wordsAdded = newWordIds.size,
            wordsAlreadyPresent = alreadyPresent,
            cardsAdded = newCards.size + missing.size,
            reviewLogsAdded = newLogs.size + progressLogs,
            wordsProgressRestored = progressRestored,
            wordsUpdated = fieldsMerged,
        )
    }

    /**
     * The file's side of an EXACT duplicate. When the file's word was edited by the user and the
     * stored one is untouched starter text (the usual case when restoring onto a fresh install), the
     * file's translation, gender, example and note replace it. Otherwise empty fields are filled and
     * a different note is appended, so nothing written on either device is lost. The Polish forms and
     * the kind stay as stored: they define the match. A changed word gets updatedAt = now, which also
     * keeps starter refreshes away from it.
     */
    private fun mergeWordFields(stored: Word, fromFile: Word, now: Long): Word {
        val fileEdited = fromFile.source != WordSource.BUILTIN || fromFile.updatedAt != fromFile.createdAt
        val storedPristine = stored.source == WordSource.BUILTIN && stored.updatedAt == stored.createdAt
        val merged = if (fileEdited && storedPristine) {
            val fileHasExample = !fromFile.examplePl.isNullOrBlank() || !fromFile.exampleFr.isNullOrBlank()
            stored.copy(
                fr = fromFile.fr,
                gender = if (stored.kind == WordKind.NOUN) fromFile.gender ?: stored.gender else stored.gender,
                examplePl = if (fileHasExample) fromFile.examplePl else stored.examplePl,
                exampleFr = if (fileHasExample) fromFile.exampleFr else stored.exampleFr,
                note = joinNotes(fromFile.note, stored.note.takeIf { fromFile.note.isNullOrBlank() }),
            )
        } else {
            MergePlanner.mergeFields(stored, fromFile, stored.updatedAt).copy(
                builtinKey = stored.builtinKey,
                createdAt = stored.createdAt,
                note = joinNotes(stored.note, fromFile.note),
            )
        }
        return if (merged == stored) stored else merged.copy(updatedAt = maxOf(now, stored.updatedAt + 1))
    }

    private fun joinNotes(first: String?, second: String?): String? {
        val a = first?.trim().orEmpty()
        val b = second?.trim().orEmpty()
        return when {
            b.isEmpty() || a.contains(b) -> a.ifEmpty { null }
            a.isEmpty() || b.contains(a) -> b
            else -> "$a\n$b"
        }
    }

    /**
     * An EXACT duplicate's progress in the file is not thrown away: per direction the card that keeps
     * more memory wins ([MergePlanner.bestCard], as on Doublons), so a backup restored with "Fusionner"
     * onto a freshly seeded install brings back every starter word's progress. The file's logs join the
     * card that survives, the stored one or the file's, minus the ones it already has (re-importing
     * one's own backup adds nothing), as Doublons moves the dropped card's logs.
     */
    private suspend fun combineProgress(
        wordId: Long,
        fileCards: List<BackupCard>,
        fileLogsByCard: Map<Long, List<BackupReviewLog>>,
        now: Long,
    ): CombinedProgress {
        if (fileCards.isEmpty()) return CombinedProgress(fileCardWon = false, logsAdded = 0)
        val stored = cards.getCardsForWord(wordId)
        val result = ArrayList<Card>()
        var won = false
        var logsAdded = 0
        for (direction in Direction.entries) {
            val mine = stored.firstOrNull { it.direction == direction }
            val fileCard = fileCards.firstOrNull { it.direction == direction }
            val theirs = fileCard?.toModel()?.copy(id = mine?.id ?: 0, wordId = wordId)
            val winner = MergePlanner.bestCard(mine, theirs) ?: continue
            val cardId = when {
                winner !== theirs -> winner.id
                mine != null -> mine.id
                else -> cards.insert(listOf(theirs)).single()
            }
            if (winner === theirs) won = true
            result += winner.copy(id = cardId)
            if (fileCard == null) continue
            val have = logs.getForCard(cardId).mapTo(HashSet()) { it.reviewedAt to it.rating }
            val added = fileLogsByCard[fileCard.id].orEmpty().map { it.toModel().copy(id = 0, cardId = cardId) }
                .filter { (it.reviewedAt to it.rating) !in have }
            logs.insert(added)
            logsAdded += added.size
        }
        if (won) cards.update(MergePlanner.coherent(result, now))
        return CombinedProgress(fileCardWon = won, logsAdded = logsAdded)
    }

    private data class CombinedProgress(val fileCardWon: Boolean, val logsAdded: Int)

    private fun validate(file: BackupFile) {
        fun fail(message: String): Nothing = throw BackupFormatException(message)
        if (file.format != BackupFile.FORMAT) fail("not a Fiszki backup (format '${file.format}')")
        if (file.formatVersion !in 1..BackupFile.FORMAT_VERSION) fail("unsupported backup version ${file.formatVersion}")
        val deckIds = file.decks.map { it.id }
        val wordIds = file.words.map { it.id }
        val cardIds = file.cards.map { it.id }
        if (deckIds.any { it <= 0 } || wordIds.any { it <= 0 } || cardIds.any { it <= 0 } || file.reviewLogs.any { it.id <= 0 }) {
            fail("ids must be positive")
        }
        if (deckIds.toSet().size != deckIds.size) fail("duplicate deck ids")
        if (wordIds.toSet().size != wordIds.size) fail("duplicate word ids")
        if (cardIds.toSet().size != cardIds.size) fail("duplicate card ids")
        if (file.reviewLogs.map { it.id }.toSet().size != file.reviewLogs.size) fail("duplicate review log ids")
        val words = wordIds.toSet()
        val decks = deckIds.toSet()
        val cards = cardIds.toSet()
        file.words.firstOrNull { it.pl.isBlank() || it.fr.isBlank() }?.let { fail("word ${it.id} has no pl or fr") }
        file.memberships.firstOrNull { it.wordId !in words || it.deckId !in decks }
            ?.let { fail("membership (${it.wordId}, ${it.deckId}) points to a missing word or deck") }
        file.cards.firstOrNull { it.wordId !in words }?.let { fail("card ${it.id} points to missing word ${it.wordId}") }
        if (file.cards.map { it.wordId to it.direction }.toSet().size != file.cards.size) fail("a word has two cards of one direction")
        file.cards.firstOrNull { it.state != FsrsState.NEW && (it.stability == null || it.difficulty == null) }
            ?.let { fail("card ${it.id} is ${it.state} without stability or difficulty") }
        file.reviewLogs.firstOrNull { it.cardId !in cards }?.let { fail("review log ${it.id} points to missing card ${it.cardId}") }
        file.reviewLogs.firstOrNull { it.rating !in 1..4 }?.let { fail("review log ${it.id} has rating ${it.rating}") }
    }
}

private fun Deck.toBackup() = BackupDeck(id = id, name = name, builtin = builtin, builtinKey = builtinKey, createdAt = createdAt)

private fun BackupDeck.toModel() = Deck(id = id, name = name, builtin = builtin, builtinKey = builtinKey, createdAt = createdAt)

private fun Word.toBackup() = BackupWord(
    id = id, pl = pl, fr = fr, kind = kind, gender = gender, plPerfective = plPerfective,
    examplePl = examplePl, exampleFr = exampleFr, note = note, source = source, builtinKey = builtinKey,
    createdAt = createdAt, updatedAt = updatedAt,
)

private fun BackupWord.toModel() = WordSanitizer.clean(
    Word(
        id = id, pl = pl, fr = fr, kind = kind, gender = gender, plPerfective = plPerfective,
        examplePl = examplePl, exampleFr = exampleFr, note = note, source = source, builtinKey = builtinKey,
        createdAt = createdAt, updatedAt = updatedAt,
    ),
)

private fun Card.toBackup() = BackupCard(
    id = id, wordId = wordId, direction = direction, status = status, state = state, step = step,
    stability = stability, difficulty = difficulty, due = due, lastReview = lastReview, reps = reps,
    lapses = lapses, scheduledDays = scheduledDays, activatedByHandover = activatedByHandover,
)

private fun BackupCard.toModel() = Card(
    id = id, wordId = wordId, direction = direction, status = status, state = state, step = step,
    stability = stability, difficulty = difficulty, due = due, lastReview = lastReview, reps = reps,
    lapses = lapses, scheduledDays = scheduledDays, activatedByHandover = activatedByHandover,
)

private fun ReviewLog.toBackup() = BackupReviewLog(
    id = id, cardId = cardId, rating = rating.value, reviewedAt = reviewedAt, elapsedDays = elapsedDays,
    scheduledDays = scheduledDays, stateBefore = stateBefore, stabilityAfter = stabilityAfter,
    difficultyAfter = difficultyAfter, durationMs = durationMs,
)

private fun BackupReviewLog.toModel() = ReviewLog(
    id = id, cardId = cardId, rating = Rating.fromValue(rating), reviewedAt = reviewedAt, elapsedDays = elapsedDays,
    scheduledDays = scheduledDays, stateBefore = stateBefore, stabilityAfter = stabilityAfter,
    difficultyAfter = difficultyAfter, durationMs = durationMs,
)

data class ImportResult(
    val decksAdded: Int,
    val wordsAdded: Int,
    /** MERGE: words skipped as exact duplicates of existing ones. */
    val wordsAlreadyPresent: Int,
    val cardsAdded: Int,
    val reviewLogsAdded: Int,
    /** MERGE: already-present words whose progress came from the file (it had more memory). */
    val wordsProgressRestored: Int = 0,
    /** MERGE: already-present words that took notes, an example or edits from the file. */
    val wordsUpdated: Int = 0,
    /** REPLACE: the file's API address was left out because the stored key belongs to another host. */
    val aiBaseUrlKept: Boolean = false,
)

class BackupFormatException(message: String) : Exception(message)
