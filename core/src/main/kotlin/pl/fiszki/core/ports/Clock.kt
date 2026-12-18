package pl.fiszki.core.ports

import java.time.ZoneId

interface Clock {
    fun nowMillis(): Long

    /** The user's time zone, for the 04:00 day boundary. */
    fun zone(): ZoneId

    companion object {
        val System: Clock = object : Clock {
            override fun nowMillis(): Long = java.lang.System.currentTimeMillis()
            override fun zone(): ZoneId = ZoneId.systemDefault()
        }
    }
}
