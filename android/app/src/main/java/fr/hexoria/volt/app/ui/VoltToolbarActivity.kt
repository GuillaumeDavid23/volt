package fr.hexoria.volt.app.ui

import android.os.Bundle
import app.organicmaps.base.BaseToolbarActivity

/** Base of the Volt screens with a toolbar: their fragment content clears the system bars ([VoltInsets]). */
abstract class VoltToolbarActivity : BaseToolbarActivity() {
    override fun onSafeCreate(savedInstanceState: Bundle?) {
        // Before super: it attaches the default fragment, whose view must get the insets too.
        VoltInsets.belowToolbar(supportFragmentManager)
        super.onSafeCreate(savedInstanceState)
    }
}
