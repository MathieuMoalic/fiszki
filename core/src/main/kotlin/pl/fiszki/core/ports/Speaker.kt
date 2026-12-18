package pl.fiszki.core.ports

import kotlinx.coroutines.flow.StateFlow

enum class SpeakerAvailability {
    /** Not initialised yet, or the engine is still starting. */
    INITIALIZING,
    READY,
    /** An engine exists but has no Polish voice: offer the TTS data install. */
    MISSING_VOICE,
    /** No TTS engine, or it failed to start. */
    UNAVAILABLE,
}

/** Speaks Polish text. Every call must be safe whatever the availability: it never throws. */
interface Speaker {
    val availability: StateFlow<SpeakerAvailability>

    /** Starts the engine if needed. Idempotent; the result shows up in [availability]. */
    fun warmUp()

    /** Speaks [text] in pl-PL, interrupting what is playing. No-op unless READY. */
    fun speak(text: String)

    fun stop()

    /** Releases the engine; a later [warmUp] or [speak] starts it again. */
    fun shutdown()
}
