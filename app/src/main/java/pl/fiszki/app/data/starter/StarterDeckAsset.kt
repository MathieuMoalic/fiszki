package pl.fiszki.app.data.starter

import android.content.res.AssetManager
import java.io.InputStream
import pl.fiszki.core.starter.StarterDeck

/** Reads the bundled starter deck (assets/starter_deck.json). */
class StarterDeckAsset(private val open: () -> InputStream) {

    constructor(assets: AssetManager, path: String = DEFAULT_PATH) : this({ assets.open(path) })

    fun load(): StarterDeck = open().bufferedReader(Charsets.UTF_8).use { StarterDeck.parse(it.readText()) }

    companion object {
        const val DEFAULT_PATH = "starter_deck.json"
    }
}
