package fr.hexoria.volt.app.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * Audio focus for navigation speech, same behaviour as Organic Maps' AudioFocusManager (sdk/sound): transient
 * focus that lets music duck, navigation guidance attributes (routed to the car by Android Auto and Bluetooth),
 * Bluetooth SCO mode kept when a hands-free device is in use. [onLost] runs on the main thread when another
 * app takes the focus (phone call, voice assistant); [onRegained] when it comes back.
 */
class NavAudioFocus(context: Context, private val onRegained: () -> Unit = {}, private val onLost: () -> Unit) {
    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private val listener = AudioManager.OnAudioFocusChangeListener { change -> main.post { onChange(change) } }

    // Typed Any so this class does not reference an API 26 class on older phones.
    private var request: Any? = null
    var held = false
        private set

    val isMusicActive: Boolean get() = audio.isMusicActive

    /** True during a phone or VoIP call: navigation speech then waits. */
    val inCall: Boolean
        get() = audio.mode == AudioManager.MODE_IN_CALL ||
            audio.mode == AudioManager.MODE_RINGTONE ||
            (audio.mode == AudioManager.MODE_IN_COMMUNICATION && !held)

    fun request(): Boolean {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val r = (request as? AudioFocusRequest) ?: AudioFocusRequest.Builder(
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            ).setAudioAttributes(ATTRIBUTES).setOnAudioFocusChangeListener(listener, main).build()
            request = r
            audio.requestAudioFocus(r)
        } else {
            @Suppress("DEPRECATION")
            audio.requestAudioFocus(
                listener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            )
        } == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        held = granted
        if (granted) {
            audio.mode =
                if (isBluetoothScoOn()) AudioManager.MODE_IN_COMMUNICATION else AudioManager.MODE_NORMAL
        }
        return granted
    }

    fun abandon() {
        if (!held) return
        held = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (request as? AudioFocusRequest)?.let { audio.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audio.abandonAudioFocus(listener)
        }
        audio.mode = AudioManager.MODE_NORMAL
    }

    private fun onChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (held) onLost()

            AudioManager.AUDIOFOCUS_GAIN, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            -> if (held) onRegained()

            // Keep speaking on LOSS_TRANSIENT_CAN_DUCK: the instruction may matter.
            else -> Unit
        }
    }

    @Suppress("DEPRECATION")
    private fun isBluetoothScoOn(): Boolean {
        if (!audio.isBluetoothScoAvailableOffCall) return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audio.communicationDevice?.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        } else {
            audio.isBluetoothScoOn
        }
    }

    companion object {
        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
}
