package io.github.namanwtf.valence

import android.app.role.RoleManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.namanwtf.valence.core.Fold
import io.github.namanwtf.valence.home.FoldWatcher
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.PhoneCheck
import io.github.namanwtf.valence.home.WidgetStep
import kotlinx.coroutines.launch
import io.github.namanwtf.valence.ui.HomeRoot
import io.github.namanwtf.valence.ui.theme.ValenceTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The home screen. It handles every configuration change itself (see the manifest), so folding, unfolding and rotating
 * never restart it: the UI state lives in this one activity and simply lays itself out again.
 */
class HomeActivity : ComponentActivity() {
    private companion object {
        const val CONFIGURE_WIDGET = 0x7a1
        const val RECONFIGURE_WIDGET = 0x7a2
        // The system's dialog that lets Valence add widgets, asked once. A fixed request code, not an activity result
        // launcher: the home activity keeps no saved state, so after Android stops the process while the dialog is open
        // a launcher's generated code would be forgotten and its result lost.
        const val BIND_WIDGET = 0x7a3
    }

    private val vm: HomeViewModel by viewModels()
    private val isDefault = mutableStateOf(false)
    private val fold = mutableStateOf<Fold?>(null)

    private val requestHomeRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault.value = isDefaultHome()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // the CI fold test counts this line: a fold or unfold must never create the activity again
        Log.i("Valence", "home screen created")
        enableEdgeToEdge()
        // no scrim behind three-button navigation: its icons follow the wallpaper instead (D33), as on Pixel phones
        window.isNavigationBarContrastEnforced = false
        // the hinge and posture, pushed by the window manager while the home screen is started
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { FoldWatcher.folds(this@HomeActivity).collect { fold.value = it } }
        }
        lifecycleScope.launch { vm.widgetSteps.collect(::take) }
        setContent {
            val look by vm.prefs.look.collectAsStateWithLifecycle()
            ValenceTheme(look) {
                // hide or show the status bar to match the setting; a swipe down still slides it back briefly
                val view = androidx.compose.ui.platform.LocalView.current
                androidx.compose.runtime.LaunchedEffect(look.hideStatusBar) {
                    val bars = androidx.core.view.WindowInsetsCompat.Type.statusBars()
                    val controller = androidx.core.view.WindowCompat.getInsetsController(window, view)
                    controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    if (look.hideStatusBar) controller.hide(bars) else controller.show(bars)
                }
                HomeRoot(vm, fold = fold.value, isDefaultHome = isDefault.value, onMakeDefault = ::askToBeDefaultHome)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isDefault.value = isDefaultHome()
        val days = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(this, newDay, days, ContextCompat.RECEIVER_NOT_EXPORTED)
        vm.onStart()
    }

    override fun onResume() {
        super.onResume()
        // after onActivityResult: a widget whose setup has just finished is placed before unused ids are freed
        vm.freeUnusedWidgets()
        // the insets are known once the window is laid out
        window.decorView.post { PhoneCheck.read(this) }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        window.decorView.post { PhoneCheck.read(this) }
    }

    // midnight, or the clock or time zone changed, while the home screen is shown: an icon pack's calendar icon follows
    private val newDay = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) = vm.icons.checkDay()
    }

    override fun onStop() {
        unregisterReceiver(newDay)
        vm.onStop()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            // the same test the platform's own launcher uses: focus held, and not brought forward from another app
            val alreadyOnHome = hasWindowFocus() && intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT == 0
            vm.onHomeIntent(alreadyOnHome)
        }
    }

    private fun take(step: WidgetStep) {
        when (step) {
            is WidgetStep.AskToBind -> try {
                @Suppress("DEPRECATION")
                startActivityForResult(step.intent, BIND_WIDGET)
            } catch (e: ActivityNotFoundException) {
                take(vm.widgetBound(false))
            }
            is WidgetStep.Configure -> try {
                vm.widgets.startConfigure(this, step.appWidgetId, if (step.again) RECONFIGURE_WIDGET else CONFIGURE_WIDGET)
            } catch (e: Exception) {
                // the widget's setup screen could not open: a new widget is not added half set up
                Log.w("Valence", "widget setup did not open: ${e.javaClass.simpleName}")
                if (!step.again) take(vm.widgetConfigured(false))
            }
            WidgetStep.Done -> Unit
        }
    }

    @Deprecated("The widget host starts the setup screen with the activity's own request codes")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        // after a restart this comes before the first frame: the screen in use is set first, so a recovered widget goes on it
        vm.setScreen(io.github.namanwtf.valence.core.FoldPolicy.screenClass(resources.configuration.smallestScreenWidthDp))
        when (requestCode) {
            BIND_WIDGET -> take(vm.widgetBound(resultCode == RESULT_OK, data?.widgetId()))
            CONFIGURE_WIDGET -> take(vm.widgetConfigured(resultCode == RESULT_OK, data?.widgetId()))
            RECONFIGURE_WIDGET -> Unit
            else -> super.onActivityResult(requestCode, resultCode, data)
        }
    }

    private fun Intent.widgetId(): Int? =
        getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID).takeIf { it != AppWidgetManager.INVALID_APPWIDGET_ID }

    private fun isDefaultHome(): Boolean {
        val roles = getSystemService(RoleManager::class.java) ?: return false
        return roles.isRoleAvailable(RoleManager.ROLE_HOME) && roles.isRoleHeld(RoleManager.ROLE_HOME)
    }

    private fun askToBeDefaultHome() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
            try {
                requestHomeRole.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            } catch (e: RuntimeException) {
                // some skins refuse the role request outright: fall through to the system's own default-home screen
            }
        }
        // MagicOS and a few other skins don't offer the HOME role to a role request, so the system dialog never appears
        // and the button looks dead. Send the person to the screen where the default home app is chosen, most specific first,
        // so the button always does something.
        for (action in listOf("android.settings.HOME_SETTINGS", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS)) {
            try {
                startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: ActivityNotFoundException) {
                // try the next, less specific screen
            }
        }
    }
}
