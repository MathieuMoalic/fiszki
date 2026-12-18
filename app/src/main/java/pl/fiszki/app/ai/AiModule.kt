package pl.fiszki.app.ai

import android.content.Context
import pl.fiszki.core.ports.AiAssistant
import pl.fiszki.core.ports.SettingsRepository

/** OkHttp adapter for [AiAssistant] (OpenAI-compatible chat completions; OpenRouter by default). */
class AiModule(
    private val context: Context,
    private val settings: SettingsRepository,
) {
    val assistant: AiAssistant by lazy { TODO("ai agent: OpenAiCompatibleAssistant") }
}
