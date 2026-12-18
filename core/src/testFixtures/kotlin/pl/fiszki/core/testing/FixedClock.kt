package pl.fiszki.core.testing

import java.time.Instant
import java.time.ZoneId
import pl.fiszki.core.ports.Clock

/** A settable clock for tests. */
class FixedClock(
    var now: Long = Instant.parse("2026-12-18T10:00:00Z").toEpochMilli(),
    private val zoneId: ZoneId = ZoneId.of("Europe/Warsaw"),
) : Clock {
    override fun nowMillis(): Long = now
    override fun zone(): ZoneId = zoneId

    fun advanceMinutes(minutes: Long) { now += minutes * 60_000L }
    fun advanceDays(days: Long) { now += days * 86_400_000L }
}
