package io.github.namanwtf.valence

import android.app.role.RoleManager
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.namanwtf.valence.core.Fold
import io.github.namanwtf.valence.home.FoldWatcher
import io.github.namanwtf.valence.home.HomeViewModel
import io.github.namanwtf.valence.home.PhoneCheck
import kotlinx.coroutines.launch
import io.github.namanwtf.valence.ui.HomeRoot
import io.github.namanwtf.valence.ui.theme.ValenceTheme

/**
 * The home screen. It handles every configuration change itself (see the manifest), so folding, unfolding and rotating
 * never restart it: the UI state lives in this one activity and simply lays itself out again.
 */
class HomeActivity : ComponentActivity() {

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
        // the hinge and posture, pushed by the window manager while the home screen is started
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { FoldWatcher.folds(this@HomeActivity).collect { fold.value = it } }
        }
        setContent {
            ValenceTheme {
                HomeRoot(vm, fold = fold.value, isDefaultHome = isDefault.value, onMakeDefault = ::askToBeDefaultHome)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isDefault.value = isDefaultHome()
        vm.onStart()
    }

    override fun onResume() {
        super.onResume()
        // the insets are known once the window is laid out
        window.decorView.post { PhoneCheck.read(this) }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        window.decorView.post { PhoneCheck.read(this) }
    }

    override fun onStop() {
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

    private fun isDefaultHome(): Boolean {
        val roles = getSystemService(RoleManager::class.java) ?: return false
        return roles.isRoleAvailable(RoleManager.ROLE_HOME) && roles.isRoleHeld(RoleManager.ROLE_HOME)
    }

    private fun askToBeDefaultHome() {
        val roles = getSystemService(RoleManager::class.java) ?: return
        if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
            requestHomeRole.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
        }
    }
}
