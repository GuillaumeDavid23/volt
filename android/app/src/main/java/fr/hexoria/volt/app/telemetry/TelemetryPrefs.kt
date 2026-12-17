package fr.hexoria.volt.app.telemetry

import android.content.Context
import androidx.core.content.edit
import fr.hexoria.volt.ev.telemetry.LocationPrecision
import fr.hexoria.volt.ev.telemetry.TelemetryConsent
import java.util.UUID

/**
 * Telemetry settings, private to the app. The device token stays on the phone: it authenticates uploads and is never
 * put in a record. Nothing is on by default.
 */
class TelemetryPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var consent: TelemetryConsent
        get() {
            val c = TelemetryConsent(
                enabled = prefs.getBoolean(KEY_ENABLED, false),
                location = runCatching { LocationPrecision.valueOf(prefs.getString(KEY_LOCATION, null) ?: "") }
                    .getOrDefault(LocationPrecision.COARSE),
                version = prefs.getInt(KEY_CONSENT_VERSION, 0),
                grantedAtMs = prefs.getLong(KEY_GRANTED_AT, 0L),
            )
            // Consent given for an older list of collected data no longer counts.
            return if (c.version == TelemetryConsent.CURRENT_VERSION) c else c.copy(enabled = false)
        }
        set(value) = prefs.edit {
            putBoolean(KEY_ENABLED, value.enabled)
            putString(KEY_LOCATION, value.location.name)
            putInt(KEY_CONSENT_VERSION, value.version)
            putLong(KEY_GRANTED_AT, value.grantedAtMs)
        }

    var serverUrl: String
        get() = prefs.getString(KEY_URL, "").orEmpty().trim().trimEnd('/')
        set(value) = prefs.edit { putString(KEY_URL, value.trim().trimEnd('/')) }

    var deviceToken: String
        get() = prefs.getString(KEY_DEVICE_TOKEN, "").orEmpty().trim()
        set(value) = prefs.edit { putString(KEY_DEVICE_TOKEN, value.trim()) }

    /** Salt of the pseudonymous ids; a new one unlinks future data from what was sent before. */
    val salt: String
        get() = prefs.getString(KEY_SALT, null) ?: resetSalt()

    fun resetSalt(): String = UUID.randomUUID().toString().also { prefs.edit { putString(KEY_SALT, it) } }

    var exitWatermarkMs: Long
        get() = prefs.getLong(KEY_EXIT_WATERMARK, 0L)
        set(value) = prefs.edit { putLong(KEY_EXIT_WATERMARK, value) }

    var lastUpload: String
        get() = prefs.getString(KEY_LAST_UPLOAD, "").orEmpty()
        set(value) = prefs.edit { putString(KEY_LAST_UPLOAD, value) }

    private companion object {
        const val NAME = "volt_test_telemetry"
        const val KEY_ENABLED = "enabled"
        const val KEY_LOCATION = "location"
        const val KEY_CONSENT_VERSION = "consent_version"
        const val KEY_GRANTED_AT = "granted_at"
        const val KEY_URL = "server_url"
        const val KEY_DEVICE_TOKEN = "device_token"
        const val KEY_SALT = "salt"
        const val KEY_EXIT_WATERMARK = "exit_watermark_ms"
        const val KEY_LAST_UPLOAD = "last_upload"
    }
}
