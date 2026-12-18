package pl.fiszki.app

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * The UI is French whatever the device language, and the strings live in the default `values/`
 * folder. Plural forms are picked with the configuration's locale, so without this an English
 * phone shows "0 mots" where French says "0 mot".
 */
internal fun Context.inFrench(): Context {
    val config = Configuration(resources.configuration)
    config.setLocale(Locale.FRANCE)
    return createConfigurationContext(config)
}
