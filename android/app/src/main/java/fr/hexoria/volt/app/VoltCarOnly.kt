package fr.hexoria.volt.app

import android.content.Context
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.location.TrackRecorder
import app.organicmaps.sdk.maplayer.subway.SubwayManager

/**
 * VoltNav is a car app: track recording, the outdoors style, the metro and the hiking and cycling routes of Organic
 * Maps are not offered. What an older version left on is closed here, without losing anything: the running recording
 * becomes a saved track, and saved tracks stay in My places. The engine and the map data are untouched.
 */
object VoltCarOnly {
    // Channel id of the recording notification of the older versions.
    private const val RECORDING_CHANNEL_ID = "TRACK RECORDING"

    /** Turns off the layers that no longer have a button. Before the first map style is chosen. */
    @JvmStatic
    fun applyAtStart() {
        if (Framework.nativeIsOutdoorsLayerEnabled()) Framework.nativeSetOutdoorsLayerEnabled(false)
        if (SubwayManager.isEnabled()) SubwayManager.setEnabled(false)
        if (Framework.nativeIsHikingLayerEnabled()) Framework.nativeSetHikingLayerEnabled(false)
        if (Framework.nativeIsCyclingLayerEnabled()) Framework.nativeSetCyclingLayerEnabled(false)
    }

    /** Saves the recording left running by an older version. True when there was one. Needs the map engine. */
    @JvmStatic
    fun finishRecording(context: Context): Boolean {
        if (!TrackRecorder.nativeIsTrackRecordingEnabled()) return false
        // False when it has fewer than two points: nothing to keep, nothing to say.
        if (TrackRecorder.saveAndStop()) {
            Toast.makeText(context, R.string.volt_recording_saved, Toast.LENGTH_LONG).show()
        }
        return true
    }

    @JvmStatic
    fun removeRecordingChannel(context: Context) =
        NotificationManagerCompat.from(context).deleteNotificationChannel(RECORDING_CHANNEL_ID)
}
