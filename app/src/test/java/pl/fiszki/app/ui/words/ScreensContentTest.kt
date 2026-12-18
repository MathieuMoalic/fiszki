package pl.fiszki.app.ui.words

import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import pl.fiszki.app.ui.decks.DeckDialog
import pl.fiszki.app.ui.decks.DecksContent
import pl.fiszki.app.ui.decks.DecksUiState
import pl.fiszki.app.ui.duplicates.DuplicatePairItem
import pl.fiszki.app.ui.duplicates.DuplicatesContent
import pl.fiszki.app.ui.duplicates.DuplicatesUiState
import pl.fiszki.app.ui.generate.GenerateActions
import pl.fiszki.app.ui.generate.GenerateContent
import pl.fiszki.app.ui.generate.GeneratePhase
import pl.fiszki.app.ui.generate.GenerateUiState
import pl.fiszki.app.ui.generate.ProposalItem
import pl.fiszki.app.ui.settings.FeedbackForm
import pl.fiszki.app.ui.settings.SettingsActions
import pl.fiszki.app.ui.settings.SettingsContent
import pl.fiszki.app.ui.settings.SettingsUiState
import pl.fiszki.app.ui.testing.ComposeHostActivityRule
import pl.fiszki.app.ui.testing.FakeStore
import pl.fiszki.app.ui.theme.FiszkiTheme
import pl.fiszki.app.ui.wordedit.WordEditActions
import pl.fiszki.app.ui.wordedit.WordEditContent
import pl.fiszki.app.ui.wordedit.WordEditUiState
import pl.fiszki.app.ui.wordedit.WordForm
import pl.fiszki.core.duplicates.DuplicateCheckResult
import pl.fiszki.core.duplicates.DuplicateKind
import pl.fiszki.core.duplicates.DuplicatePair
import pl.fiszki.core.duplicates.ExactDuplicate
import pl.fiszki.core.duplicates.NearDuplicate
import pl.fiszki.core.feedback.FeedbackKind
import pl.fiszki.core.duplicates.NearReason
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.AiCardProposal
import pl.fiszki.core.ports.SpeakerAvailability

/** Compose checks of the stateless screen bodies: French labels, duplicate feedback, empty states. */
@RunWith(AndroidJUnit4::class)
@Config(application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class ScreensContentTest {
    val compose = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(ComposeHostActivityRule()).around(compose)

    private val kawa = Word(id = 7, pl = "kawa", fr = "le café", kind = WordKind.NOUN, gender = Gender.F)
    private val cafe = Deck(id = 2, name = "Café")

    private fun show(content: @Composable () -> Unit) = compose.setContent { FiszkiTheme { content() } }

    @Test
    fun wordListShowsChipsAndAspectPairs() {
        val verb = Word(id = 8, pl = "robić", plPerfective = "zrobić", fr = "faire", kind = WordKind.VERB)
        show {
            WordsContent(
                state = WordsUiState(
                    loading = false,
                    items = listOf(WordListItem(kawa, listOf("Café")), WordListItem(verb, emptyList())),
                    totalInFilter = 2,
                ),
                onQueryChange = {}, onFilterChange = {}, onAddWord = {}, onEditWord = {},
                onOpenDecks = {}, onOpenGenerate = {}, onOpenDuplicates = {},
            )
        }
        compose.onNodeWithText("robić / zrobić").assertIsDisplayed()
        compose.onNodeWithText("f.").assertIsDisplayed()
        compose.onNodeWithText("Verbe").assertIsDisplayed()
        compose.onNodeWithText("2 mots").assertIsDisplayed()
    }

    @Test
    fun searchFieldKeepsEveryLetterWhileTheListLagsBehind() {
        // The list state never catches up here, as when filtering runs on a busy background thread.
        val vm = WordsViewModel(
            FakeStore().wordRepository, FakeStore().deckRepository, androidx.lifecycle.SavedStateHandle(),
            pl.fiszki.app.ui.navigation.NO_ID, kotlinx.coroutines.test.StandardTestDispatcher(),
        )
        show {
            WordsContent(
                state = WordsUiState(loading = false),
                query = vm.query,
                onQueryChange = vm::onQueryChange, onFilterChange = {}, onAddWord = {}, onEditWord = {},
                onOpenDecks = {}, onOpenGenerate = {}, onOpenDuplicates = {},
            )
        }
        "lekarz".forEach { compose.onNodeWithTag("words_search").performTextInput(it.toString()) }
        compose.onNodeWithTag("words_search").assertTextContains("lekarz")
        assertEquals("lekarz", vm.query)
    }

    @Test
    fun emptySearchExplainsDiacritics() {
        show {
            WordsContent(
                state = WordsUiState(loading = false, query = "zolw", totalInFilter = 3),
                onQueryChange = {}, onFilterChange = {}, onAddWord = {}, onEditWord = {},
                onOpenDecks = {}, onOpenGenerate = {}, onOpenDuplicates = {},
            )
        }
        compose.onNodeWithText("Aucun résultat pour «\u00A0zolw\u00A0»").assertIsDisplayed()
    }

    @Test
    fun exactDuplicateBlocksSaveAndOffersOpenAndAddToDeck() {
        var opened = -1L
        show {
            WordEditContent(
                state = WordEditUiState(
                    isNew = true,
                    loading = false,
                    form = WordForm(pl = "kawa", fr = "café", deckIds = setOf(cafe.id)),
                    decks = listOf(cafe),
                    duplicates = DuplicateCheckResult(exact = listOf(ExactDuplicate(kawa, "kawa"))),
                ),
                actions = WordEditActions(onOpenWord = { opened = it }),
            )
        }
        compose.onNodeWithTag("duplicate_exact").performScrollTo()
        compose.onNodeWithText("Ce mot existe déjà").assertIsDisplayed()
        compose.onNodeWithText("Ajouter à ce paquet").assertIsDisplayed()
        compose.onNodeWithText("Ouvrir").performClick()
        assertEquals(kawa.id, opened)
        compose.onNodeWithTag("word_save").assertIsNotEnabled()
    }

    @Test
    fun nearDuplicateWarnsAndNounShowsGender() {
        show {
            WordEditContent(
                state = WordEditUiState(
                    isNew = true,
                    loading = false,
                    form = WordForm(pl = "kawka", fr = "le café", kind = WordKind.NOUN),
                    duplicates = DuplicateCheckResult(near = listOf(NearDuplicate(kawa, setOf(NearReason.SAME_FRENCH_MEANING)))),
                ),
                actions = WordEditActions(),
            )
        }
        compose.onNodeWithTag("duplicate_near").performScrollTo()
        compose.onNodeWithText("Doublon possible\u202F?").assertIsDisplayed()
        compose.onNodeWithText("même sens en français").assertIsDisplayed()
        compose.onNodeWithText("féminin").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Au nominatif singulier").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun verbFormAsksForThePerfective() {
        show {
            WordEditContent(
                state = WordEditUiState(isNew = false, loading = false, form = WordForm(pl = "robić", fr = "faire", kind = WordKind.VERB)),
                actions = WordEditActions(),
            )
        }
        compose.onNodeWithText("Modifier un mot").assertIsDisplayed()
        compose.onNodeWithText("Polonais (imperfectif)").assertIsDisplayed()
        compose.onNodeWithText("Perfectif").assertIsDisplayed()
    }

    @Test
    fun generateResultsShowHiddenCountAndNearFlag() {
        val near = NearDuplicate(kawa, setOf(NearReason.SAME_FRENCH_MEANING))
        show {
            GenerateContent(
                state = GenerateUiState(
                    topic = "café",
                    hasApiKey = true,
                    phase = GeneratePhase.Results,
                    alreadyPresent = 1,
                    items = listOf(
                        ProposalItem(1, AiCardProposal(pl = "herbata", fr = "le thé", kind = WordKind.NOUN, gender = Gender.F)),
                        ProposalItem(2, AiCardProposal(pl = "kawusia", fr = "le café", kind = WordKind.NOUN), near = listOf(near)),
                        ProposalItem(3, AiCardProposal(pl = "pić", plPerfective = "wypić", fr = "boire", kind = WordKind.VERB)),
                    ),
                ),
                actions = GenerateActions(),
            )
        }
        compose.onNodeWithText("Enregistrer 2 mots").assertIsDisplayed()
        compose.onNodeWithTag("generate_list").performScrollToNode(hasTestTag("generate_already_present"))
        compose.onNodeWithText("1 mot déjà présent a été masqué.").assertIsDisplayed()
        compose.onNodeWithTag("generate_list").performScrollToNode(hasText("Doublon possible\u202F?", substring = true))
        compose.onNodeWithTag("generate_near_2", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Enregistrer 2 mots").assertIsDisplayed()
        compose.onNodeWithTag("generate_list").performScrollToNode(hasText("pić / wypić"))
        compose.onNodeWithText("pić / wypić").assertIsDisplayed()
    }

    @Test
    fun settingsMaskTheKeyAndOfferTheVoiceInstall() {
        var installs = 0
        show {
            SettingsContent(
                state = SettingsUiState(
                    ai = AiSettings(hasApiKey = true),
                    apiKeyDraft = "sk-visible-secret",
                    tts = SpeakerAvailability.MISSING_VOICE,
                ),
                actions = SettingsActions(onInstallVoice = { installs++ }),
            )
        }
        compose.onNodeWithTag("ai_key").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("•".repeat("sk-visible-secret".length))),
        )
        compose.onNodeWithText("Clé API enregistrée (chiffrée sur l’appareil)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Installer la voix polonaise").performScrollTo().performClick()
        assertEquals(1, installs)
    }

    @Test
    fun feedbackFormPicksAKindAndTakesText() {
        var kind = FeedbackKind.BUG
        var text = ""
        show {
            var k by remember { mutableStateOf(kind) }
            var t by remember { mutableStateOf(text) }
            FeedbackForm(kind = k, text = t, onKind = { k = it; kind = it }, onText = { t = it; text = it })
        }
        compose.onNodeWithText("Mot incorrect").assertIsDisplayed()
        compose.onNodeWithTag("feedback_kind_CONTENT").performClick()
        compose.onNodeWithTag("feedback_text").performTextInput("kawa est féminin")
        assertEquals(FeedbackKind.CONTENT, kind)
        assertEquals("kawa est féminin", text)
        compose.onNodeWithText("La version de l’app, d’Android et le modèle du téléphone sont ajoutés. Rien n’est envoyé avant que vous validiez sur GitHub.").assertIsDisplayed()
    }

    @Test
    fun settingsOffersToSendFeedback() {
        show { SettingsContent(state = SettingsUiState(), actions = SettingsActions()) }
        compose.onNodeWithTag("feedback_open").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Envoyer un retour").assertIsDisplayed()
    }

    @Test
    fun mergeDialogExplainsWhatIsKept() {
        val other = Word(id = 9, pl = "Kawa", fr = "café", kind = WordKind.NOUN)
        val item = DuplicatePairItem(DuplicatePair(kawa, other, DuplicateKind.EXACT), keep = kawa, drop = other, keepReviews = 5, dropReviews = 0)
        show { DuplicatesContent(state = DuplicatesUiState(loading = false, items = listOf(item), confirmMerge = item)) }
        compose.onNodeWithText("Fusionner ces mots\u202F?").assertIsDisplayed()
        compose.onNodeWithText("«\u00A0kawa\u00A0» est conservé, «\u00A0Kawa\u00A0» est supprimé.").assertIsDisplayed()
        compose.onNodeWithText("• Tout l’historique de révision est conservé.").assertIsDisplayed()
    }

    @Test
    fun deleteDeckDialogSaysWordsStay() {
        val deck = DeckWithCount(cafe, 3)
        show { DecksContent(state = DecksUiState(loading = false, decks = listOf(deck), dialog = DeckDialog.Delete(deck))) }
        compose.onNodeWithText("Supprimer «\u00A0Café\u00A0»\u202F?").assertIsDisplayed()
        compose.onNodeWithText(
            "Seul le paquet est supprimé\u00A0: ses mots et leur progression restent dans vos autres paquets, ou dans «\u00A0Sans paquet\u00A0».",
        ).assertIsDisplayed()
    }
}
