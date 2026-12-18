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
            AiError.InvalidApiKey, AiError.EndpointNotFound, AiError.CleartextBlocked, AiError.Forbidden,
            AiError.InsufficientCredits(),
            AiError.InsufficientCredits(3000),
        )
        val messages = errors.map { it.message(resources) }

        messages.forEach { assertTrue(it, it.isNotBlank() && !it.contains("%")) }
        assertEquals(errors.size, messages.toSet().size)
    }

    @Test
    fun detailsAreFormattedIn() {
        assertEquals("Trop de requêtes (429). Réessayez dans 30 s.", AiError.RateLimited(30).message(resources))
        assertTrue(AiError.ModelNotFound("openai/gpt-x").message(resources).contains("«\u00A0openai/gpt-x\u00A0»"))
        assertEquals(
            "Erreur du serveur (502). Réessayez plus tard.\nDétail du fournisseur\u00A0: Upstream down",
            AiError.Server(502, "Upstream down").message(resources),
        )
        assertTrue("403 does not speak of 401", !AiError.Forbidden.message(resources).contains("401"))
        assertEquals("Erreur du serveur (500). Réessayez plus tard.", AiError.Server(500, " ").message(resources))
    }
}
