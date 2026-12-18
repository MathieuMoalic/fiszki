package pl.fiszki.app.ui.study.fakes

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.ports.Clock

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

class TestClock(
    var now: Long = Instant.parse("2026-12-18T10:00:00Z").toEpochMilli(),
    private val zoneId: ZoneId = ZoneId.of("Europe/Warsaw"),
) : Clock {
    override fun nowMillis(): Long = now
    override fun zone(): ZoneId = zoneId
    fun advanceSeconds(seconds: Long) { now += seconds * 1000 }
}

object Samples {
    val kawa = Word(id = 1, pl = "kawa", fr = "le café", kind = WordKind.NOUN, gender = Gender.F,
        examplePl = "Piję kawę rano.", exampleFr = "Je bois du café le matin.")
    val robic = Word(id = 2, pl = "robić", fr = "faire", kind = WordKind.VERB, plPerfective = "zrobić")
    val dom = Word(id = 3, pl = "dom", fr = "la maison", kind = WordKind.NOUN, gender = Gender.M)

    fun card(
        id: Long,
        word: Word,
        direction: Direction = Direction.PL_FR,
        state: FsrsState = FsrsState.NEW,
        status: CardStatus = CardStatus.ACTIVE,
    ): CardWithWord = CardWithWord(
        card = Card(id = id, wordId = word.id, direction = direction, status = status, state = state, due = 0L),
        word = word,
    )
}

/**
 * Registers ComponentActivity with Robolectric's package manager so Compose tests also run on the
 * release unit-test variant, whose manifest lacks the debug-only ui-test-manifest activity.
 * Must run before the compose rule: use `@get:Rule(order = 0)`.
 */
class RegisterComponentActivityRule : TestWatcher() {
    override fun starting(description: Description) {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        org.robolectric.Shadows.shadowOf(context.packageManager).addActivityIfNotPresent(
            android.content.ComponentName(context, androidx.activity.ComponentActivity::class.java),
        )
    }
}
