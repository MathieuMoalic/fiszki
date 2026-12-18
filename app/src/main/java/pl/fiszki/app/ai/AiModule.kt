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
        /**
         * Answers are not streamed, so the read timeout covers the whole generation: 15 cards from a
         * thinking model took about 25 s against the LLM gateway, and 50 cards take a few times that.
         */
        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .readTimeout(150, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
