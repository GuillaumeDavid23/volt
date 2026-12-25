package fr.hexoria.volt.app.voice

import android.content.Context
import android.content.res.Configuration
import androidx.core.os.ConfigurationCompat
import app.organicmaps.sdk.util.Config
import java.util.Locale

/** The language of the texts of this context. */
fun Context.textLocale(): Locale = ConfigurationCompat.getLocales(resources.configuration)[0] ?: Locale.getDefault()

/** [context] with the texts of the voice's language: the app may be in another one. */
fun spokenContext(context: Context): Context {
    val language = Config.TTS.getLanguage()
    if (language.isEmpty()) return context
    val locale = Locale.forLanguageTag(language)
    if (locale.language == context.textLocale().language) return context
    return context.createConfigurationContext(
        Configuration(context.resources.configuration).apply { setLocale(locale) },
    )
}
