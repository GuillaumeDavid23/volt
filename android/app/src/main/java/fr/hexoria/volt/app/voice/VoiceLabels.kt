package fr.hexoria.volt.app.voice

import android.content.Context
import android.speech.tts.Voice
import app.organicmaps.R
import fr.hexoria.volt.ev.voice.VoiceAvailability

/** Offline, network or not downloaded, from what the engine reports for this voice. */
val Voice.availability: VoiceAvailability
    get() = VoiceAvailability.of(isNetworkConnectionRequired, runCatching { features }.getOrNull())

/** Offline voices first, then by quality. */
val VOICE_ORDER: Comparator<Voice> = compareBy<Voice> { it.availability.ordinal }.thenByDescending { it.quality }

/** Voice name with its availability, so a network voice is never mistaken for an offline one. */
fun Context.voiceLabel(v: Voice): String = when (v.availability) {
    VoiceAvailability.OFFLINE -> getString(R.string.volt_voice_offline_voice, v.name)
    VoiceAvailability.NETWORK -> getString(R.string.volt_voice_lab_network_voice, v.name)
    VoiceAvailability.NOT_INSTALLED -> getString(R.string.volt_voice_not_installed_voice, v.name)
}
