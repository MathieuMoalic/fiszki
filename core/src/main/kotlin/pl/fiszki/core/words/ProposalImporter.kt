package pl.fiszki.core.words

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.fiszki.core.duplicates.DuplicateCheckResult
import pl.fiszki.core.duplicates.DuplicateChecker
import pl.fiszki.core.duplicates.NearDuplicate
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository

/**
 * Screens AI proposals against the collection and saves the ones the user keeps.
 * Exact duplicates (of the collection or of an earlier proposal in the same batch) are hidden and
 * counted as "déjà présents"; near duplicates are flagged.
 */
class ProposalImporter(
    private val words: WordRepository,
    private val cards: CardRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
    /** Where the index over the whole collection is built: off the caller's (UI) thread. */
    private val compute: CoroutineContext = Dispatchers.Default,
) {
    /**
     * Proposals with a blank pl or fr are dropped (not counted). A near duplicate of an earlier
     * proposal in the batch is flagged with that proposal as [NearDuplicate.existing] (negative id).
     * [shown] are proposals already on screen from an earlier batch: a repeat of one is hidden too.
     */
    suspend fun screen(proposals: List<AiCardProposal>, shown: List<AiCardProposal> = emptyList()): ScreenedProposals {
        val all = words.getAllWords()
        return withContext(compute) {
            val checker = DuplicateChecker(all)
            shown.forEachIndexed { index, p -> checker.add(p.toWord(id = SHOWN_ID_BASE - index, source = WordSource.AI, now = 0)) }
            screen(proposals, checker)
        }
    }

    /**
     * The duplicate check of each proposal against the collection and the proposals before it, in
     * order, without dropping any: for a list restored after process death, where words saved since
     * then are now exact duplicates.
     */
    suspend fun recheck(proposals: List<AiCardProposal>): List<DuplicateCheckResult> {
        val all = words.getAllWords()
        return withContext(compute) {
            val checker = DuplicateChecker(all)
            proposals.mapIndexed { index, raw ->
                val proposal = WordSanitizer.clean(raw)
                val result = checker.check(proposal.toCandidate())
                if (!result.isExact) checker.add(proposal.toWord(id = -(index + 1L), source = WordSource.AI, now = 0))
                result
            }
        }
    }

    private fun screen(proposals: List<AiCardProposal>, checker: DuplicateChecker): ScreenedProposals {
        var alreadyPresent = 0
        val items = mutableListOf<ScreenedProposal>()
        proposals.forEachIndexed { index, raw ->
            val proposal = WordSanitizer.clean(raw)
            if (proposal.pl.isEmpty() || proposal.fr.isEmpty()) return@forEachIndexed
            val result = checker.check(proposal.toCandidate())
            if (result.isExact) {
                alreadyPresent++
            } else {
                items += ScreenedProposal(proposal, result.near)
                checker.add(proposal.toWord(id = -(index + 1L), source = WordSource.AI, now = 0))
            }
        }
        return ScreenedProposals(items, alreadyPresent)
    }

    /**
     * Saves [proposals] as words of [source] in [deckIds], re-checking exact duplicates (against the
     * collection and the batch) and silently skipping them; returns the new ids in order.
     */
    suspend fun save(
        proposals: List<AiCardProposal>,
        deckIds: Set<Long>,
        source: WordSource = WordSource.AI,
    ): List<Long> = transactions.inTransaction {
        val checker = DuplicateChecker(words.getAllWords())
        val now = clock.nowMillis()
        val ids = mutableListOf<Long>()
        for (raw in proposals) {
            val proposal = WordSanitizer.clean(raw)
            if (proposal.pl.isEmpty() || proposal.fr.isEmpty()) continue
            if (checker.check(proposal.toCandidate()).isExact) continue
            val word = proposal.toWord(id = 0, source = source, now = now)
            val id = words.insert(word)
            cards.insert(Card.newPair(id, now))
            words.setDecks(id, deckIds)
            checker.add(word.copy(id = id))
            ids += id
        }
        ids
    }

    private fun AiCardProposal.toWord(id: Long, source: WordSource, now: Long): Word = WordSanitizer.clean(
        Word(
            id = id,
            pl = pl,
            fr = fr,
            kind = kind,
            gender = gender,
            plPerfective = plPerfective,
            examplePl = examplePl,
            exampleFr = exampleFr,
            note = note,
            source = source,
            createdAt = now,
            updatedAt = now,
        ),
    )
}

private const val SHOWN_ID_BASE = -1_000_000L

data class ScreenedProposals(
    val items: List<ScreenedProposal>,
    /** Proposals hidden because the collection (or the batch) already has them. */
    val alreadyPresent: Int,
)

data class ScreenedProposal(
    /** Trimmed and cleaned (no gender on non-nouns, no perfective on non-verbs). */
    val proposal: AiCardProposal,
    /** Empty when the proposal looks new. */
    val nearDuplicates: List<NearDuplicate>,
)
