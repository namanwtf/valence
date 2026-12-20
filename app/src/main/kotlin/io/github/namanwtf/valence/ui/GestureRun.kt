package io.github.namanwtf.valence.ui

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.View
import android.widget.Toast
import io.github.namanwtf.valence.core.GestureAction
import io.github.namanwtf.valence.core.GestureAction.Kind
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.SystemActions
import io.github.namanwtf.valence.lock.ScreenLock

/** Does what a home screen gesture was given (D37). Nothing for [Kind.NOTHING]. */
fun runGesture(action: GestureAction, context: Context, vm: HomeViewModel, view: View?) {
    when (action.kind) {
        Kind.NOTHING -> Unit
        Kind.DRAWER -> vm.openDrawer()
        Kind.SEARCH -> vm.openDrawer(focusSearch = true)
        Kind.NOTIFICATIONS -> SystemActions.expandNotifications(context)
        Kind.QUICK_SETTINGS -> SystemActions.expandQuickSettings(context)
        Kind.NOW -> vm.showNow(vm.ui.value.screen)
        Kind.LOCK -> global(context, AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        Kind.RECENTS -> global(context, AccessibilityService.GLOBAL_ACTION_RECENTS)
        Kind.SCREENSHOT -> global(context, AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
        Kind.POWER_MENU -> global(context, AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
        Kind.APP -> {
            val app = vm.catalog.apps.value.firstOrNull { it.key.toString() == action.app }
            if (app == null || !vm.launch(app, view, null)) {
                Toast.makeText(context, "The app for this gesture is not installed", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

private fun global(context: Context, action: Int) {
    if (ScreenLock.global(action)) return
    Toast.makeText(context, "Allow Valence's gestures in Android's accessibility settings first", Toast.LENGTH_SHORT).show()
}

/** The action's name, as Settings and TalkBack say it. [appLabel] names the app for [Kind.APP]. */
fun GestureAction.label(appLabel: (String) -> String?): String = when (kind) {
    Kind.NOTHING -> "Nothing"
    Kind.DRAWER -> "Open the app drawer"
    Kind.SEARCH -> "Search"
    Kind.NOTIFICATIONS -> "Notifications"
    Kind.QUICK_SETTINGS -> "Quick settings"
    Kind.NOW -> "Engram page"
    Kind.LOCK -> "Lock the phone"
    Kind.RECENTS -> "Recent apps"
    Kind.SCREENSHOT -> "Take a screenshot"
    Kind.POWER_MENU -> "Power menu"
    Kind.APP -> "Open " + (app?.let(appLabel) ?: "an app that is not installed")
}
