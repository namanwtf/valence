package io.github.namanwtf.valence

import android.app.role.RoleManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import io.github.namanwtf.valence.ui.HomeRoot
import io.github.namanwtf.valence.ui.theme.ValenceTheme

/**
 * The home screen. It handles every configuration change itself (see the manifest), so folding, unfolding and rotating
 * never restart it: the UI state lives in this one activity and simply lays itself out again.
 */
class HomeActivity : ComponentActivity() {

    private val requestHomeRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ValenceTheme {
                HomeRoot(
                    isDefaultHome = ::isDefaultHome,
                    onMakeDefault = ::askToBeDefaultHome,
                )
            }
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
