package pl.fiszki.core.words

import pl.fiszki.core.duplicates.NearDuplicate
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
) {
    suspend fun screen(proposals: List<AiCardProposal>): ScreenedProposals = TODO("core agent")

    /** Saves [proposals] as words of [source] in [deckIds], re-checking exact duplicates; returns new ids. */
    suspend fun save(
        proposals: List<AiCardProposal>,
        deckIds: Set<Long>,
        source: WordSource = WordSource.AI,
    ): List<Long> = TODO("core agent")
}

data class ScreenedProposals(
    val items: List<ScreenedProposal>,
    /** Proposals hidden because the collection (or the batch) already has them. */
    val alreadyPresent: Int,
)

data class ScreenedProposal(
    val proposal: AiCardProposal,
    /** Empty when the proposal looks new. */
    val nearDuplicates: List<NearDuplicate>,
)
