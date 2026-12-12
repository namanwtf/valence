package io.github.namanwtf.valence.home

import android.app.Activity
import android.app.role.RoleManager
import android.os.Build
import android.provider.Settings
import android.view.WindowInsets
import io.github.namanwtf.valence.core.FoldPolicy
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.core.compat.Compat
import io.github.namanwtf.valence.core.compat.PhoneFacts
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the home window sees of the phone (no permission needed), for the compatibility check. Read when home resumes. */
object PhoneCheck {
    private val _facts = MutableStateFlow<PhoneFacts?>(null)
    val facts: StateFlow<PhoneFacts?> = _facts

    fun read(activity: Activity) {
        val insets = activity.window.decorView.rootWindowInsets ?: return
        val density = activity.resources.displayMetrics.density
        val nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom / density
        val tappable = insets.getInsets(WindowInsets.Type.tappableElement()).bottom / density
        val roles = activity.getSystemService(RoleManager::class.java)
        _facts.value = PhoneFacts(
            sdk = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            display = Build.DISPLAY.orEmpty(),
            largeScreen = FoldPolicy.screenClass(activity.resources.configuration.smallestScreenWidthDp) == ScreenClass.INNER,
            navBarBottomDp = nav,
            tappableBottomDp = tappable,
            isDefaultHome = roles?.isRoleHeld(RoleManager.ROLE_HOME) == true,
            navigationMode = navigationMode(activity),
        )
    }

    /** The phone's own navigation setting (0 three buttons, 1 two buttons, 2 gestures), or -1 when it cannot be read. */
    private fun navigationMode(activity: Activity): Int = try {
        Settings.Secure.getInt(activity.contentResolver, "navigation_mode", Compat.NAV_MODE_UNKNOWN)
    } catch (e: SecurityException) {
        Compat.NAV_MODE_UNKNOWN
    }
}
