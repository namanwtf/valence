package io.github.namanwtf.valence.home

import android.app.Activity
import android.app.role.RoleManager
import android.os.Build
import android.view.WindowInsets
import io.github.namanwtf.valence.core.FoldPolicy
import io.github.namanwtf.valence.core.ScreenClass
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
        )
    }
}
