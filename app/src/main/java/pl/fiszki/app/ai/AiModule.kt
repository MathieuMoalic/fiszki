package pl.fiszki.app.ai

import android.content.Context
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.SettingsRepository

/** OkHttp adapter for [AiAssistant] (OpenAI-compatible chat completions; OpenRouter by default). */
class AiModule(
    private val context: Context,
    private val settings: SettingsRepository,
) {
    val httpClient: OkHttpClient by lazy { defaultHttpClient() }

    val assistant: AiAssistant by lazy {
        OpenAiCompatibleAssistant(ChatCompletionsClient(httpClient)) {
            val ai: AiSettings = settings.getAiSettings()
            AiConfig(baseUrl = ai.baseUrl, model = ai.model, apiKey = settings.getApiKey())
        }
    }

    companion object {
        /** Generating 15 cards with a large model can take close to a minute. */
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
