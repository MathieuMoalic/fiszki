package pl.fiszki.app.data.starter

import android.content.res.AssetManager
import java.io.InputStream
import pl.fiszki.core.starter.StarterDeck

/** Reads the bundled starter deck (assets/starter_deck.json). */
class StarterDeckAsset(private val open: () -> InputStream) {

    constructor(assets: AssetManager, path: String = DEFAULT_PATH) : this({ assets.open(path) })

    fun load(): StarterDeck = open().bufferedReader(Charsets.UTF_8).use { StarterDeck.parse(it.readText()) }

    /**
     * The asset's version without decoding its words: every cold start asks, and the full decode
     * would hold the first frame back on a slow phone. The version is the asset's first key; a file
     * laid out otherwise falls back to the full decode.
     */
    fun version(): Int {
        val head = open().use { stream ->
            val buffer = ByteArray(HEAD_BYTES)
            val read = stream.readNBytesCompat(buffer)
            String(buffer, 0, read, Charsets.UTF_8)
        }
        return VERSION.find(head)?.groupValues?.get(1)?.toIntOrNull() ?: load().version
    }

    private fun InputStream.readNBytesCompat(buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    companion object {
        const val DEFAULT_PATH = "starter_deck.json"
        private const val HEAD_BYTES = 256
        private val VERSION = Regex("""^\s*\{\s*"version"\s*:\s*(\d+)\s*,""")
    }
}
