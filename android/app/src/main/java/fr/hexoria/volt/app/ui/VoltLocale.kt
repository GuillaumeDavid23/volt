package fr.hexoria.volt.app.ui

import android.content.Context
import androidx.core.os.ConfigurationCompat
import java.util.Locale

/** The first locale of the screen; `Configuration.locales` itself needs Android 7 and minSdk is 23. */
internal fun uiLocale(context: Context): Locale =
    ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()
