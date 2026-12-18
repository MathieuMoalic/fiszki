package pl.fiszki.app.ai

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import pl.fiszki.core.ports.AiError

@RunWith(AndroidJUnit4::class)
class AiErrorMessagesTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun everyErrorHasAFrenchMessage() {
        val errors = listOf(
            AiError.NoApiKey, AiError.Unauthorized, AiError.RateLimited(), AiError.ModelNotFound("m"),
            AiError.Network(), AiError.Timeout, AiError.Server(500), AiError.BadResponse(), AiError.InvalidBaseUrl,
            AiError.InvalidApiKey, AiError.EndpointNotFound, AiError.CleartextBlocked,
        )
        val messages = errors.map { it.message(resources) }

        messages.forEach { assertTrue(it, it.isNotBlank() && !it.contains("%")) }
        assertEquals(errors.size, messages.toSet().size)
    }

    @Test
    fun detailsAreFormattedIn() {
        assertEquals("Trop de requêtes (429). Réessayez dans 30 s.", AiError.RateLimited(30).message(resources))
        assertTrue(AiError.ModelNotFound("openai/gpt-x").message(resources).contains("« openai/gpt-x »"))
        assertEquals("Erreur du serveur (502) : Upstream down", AiError.Server(502, "Upstream down").message(resources))
        assertEquals("Erreur du serveur (500). Réessayez plus tard.", AiError.Server(500, " ").message(resources))
    }
}
