package fr.hexoria.volt.app.testers

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import app.organicmaps.R
import fr.hexoria.volt.ev.testers.RecoveryCode

/** The recovery code given once by the server: volt_part_recovery_code.xml. */
internal object RecoveryCodePage {
    /** Survives a rotation, never the end of the process: the code must not reach the disk. */
    class Shown : ViewModel() {
        internal val given = MutableLiveData<String?>()
        var code: String? by given::value
    }

    fun bind(view: View, shown: Shown, done: () -> Unit) {
        view.findViewById<View>(R.id.volt_profile_code_copy).setOnClickListener {
            val label = it.context.getString(R.string.volt_profile_recover_code)
            val clip = ClipData.newPlainText(label, text(shown))
            // Android 13 and later show what was copied: not this.
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
            it.context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            Toast.makeText(it.context, R.string.volt_profile_code_copied, Toast.LENGTH_LONG).show()
        }
        view.findViewById<View>(R.id.volt_profile_code_done).setOnClickListener {
            shown.code = null
            done()
        }
    }

    fun fill(view: View, shown: Shown) {
        view.findViewById<TextView>(R.id.volt_profile_code).text = text(shown)
    }

    private fun text(shown: Shown) = shown.code?.let(RecoveryCode::show).orEmpty()
}
