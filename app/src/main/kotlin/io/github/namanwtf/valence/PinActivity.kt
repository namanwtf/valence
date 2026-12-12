package io.github.namanwtf.valence

import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import android.content.pm.LauncherApps
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.namanwtf.valence.core.FoldPolicy
import io.github.namanwtf.valence.core.ShortcutItem
import io.github.namanwtf.valence.data.IconCache
import io.github.namanwtf.valence.ui.theme.ValenceTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Another app asks to put one of its shortcuts on the home screen. Valence shows its icon, name and app, and adds it to the
 * first place with room on the screen in use only when the person taps Add. A request for something other than a shortcut,
 * or for a profile this phone does not have, is refused at once; one Android does not hold the pin for after Add (a request
 * another app made up) is not added.
 */
class PinActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val apps = getSystemService(LauncherApps::class.java)
        val request = runCatching { apps.getPinItemRequest(intent) }.getOrNull()
        val shortcut = request?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT }?.shortcutInfo
        // only a shortcut of a profile this phone has (Android's own requests always are)
        val known = shortcut != null && runCatching { shortcut.userHandle in apps.profiles }.getOrDefault(false)
        if (request == null || shortcut == null || !known) {
            finish()
            return
        }
        val label = (shortcut.shortLabel ?: shortcut.longLabel)?.toString().orEmpty()
        val appName = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(shortcut.`package`, 0)).toString()
        }.getOrNull()

        setContent {
            ValenceTheme {
                val px = with(LocalDensity.current) { 56.dp.roundToPx() }
                val icon: ImageBitmap? by produceState<ImageBitmap?>(null) {
                    value = withContext(Dispatchers.Default) {
                        runCatching {
                            apps.getShortcutIconDrawable(shortcut, resources.displayMetrics.densityDpi)?.let {
                                graph.icons.renderDrawable(it, IconCache.IconLook(px, graph.prefs.look.value.iconShape, null, 0))
                            }
                        }.getOrNull()
                    }
                }
                var adding by remember { mutableStateOf(false) }
                AlertDialog(
                    // once Add is tapped the dialog waits for the add to finish: it cannot be left half way
                    onDismissRequest = { if (!adding) finish() },
                    icon = { icon?.let { Image(it, contentDescription = null, modifier = Modifier.size(56.dp)) } },
                    title = { Text("Add to the home screen?") },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label.ifEmpty { "A shortcut" })
                            if (appName != null) {
                                Spacer(Modifier.height(4.dp))
                                Text("From $appName")
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = !adding, onClick = {
                            adding = true
                            add(request, ShortcutItem("", shortcut.`package`, shortcut.id, graph.catalog.serialOf(shortcut.userHandle), label))
                        }) { Text("Add") }
                    },
                    dismissButton = { TextButton(enabled = !adding, onClick = ::finish) { Text("Cancel") } },
                )
            }
        }
    }

    // off the main thread, and in a scope of its own: once Add is tapped the add is finished even if the dialog goes (Home
    // pressed), so a pin Android holds is never left out of the layout
    private fun add(request: LauncherApps.PinItemRequest, item: ShortcutItem) {
        val app = applicationContext
        val screen = FoldPolicy.screenClass(resources.configuration.smallestScreenWidthDp)
        adds.launch {
            val accepted = try {
                request.accept()
            } catch (e: RuntimeException) {
                Log.w("Valence", "pin request not accepted: ${e.javaClass.simpleName}")
                false
            }
            // only a pin Android really holds now goes on the home screen: a request another app made up holds none
            if (accepted && app.graph.shortcuts.holds(item.packageName, item.user, item.shortcutId)) {
                val home = app.graph.home
                home.edit { d ->
                    // already on this screen: Android holds the pin again, nothing is added twice
                    val shown = d.items.values.any {
                        it is ShortcutItem && it.packageName == item.packageName && it.shortcutId == item.shortcutId &&
                            it.user == item.user && d.screen(screen).shows(it.id)
                    }
                    if (shown) null else home.edits.addShortcut(d, screen, item)
                }
                // written now: this may be the last thing the process does for a while
                home.saveNow()
            } else if (accepted) {
                Log.w("Valence", "pin request not held by the system: ignored")
            }
            withContext(Dispatchers.Main) { finish() }
        }
    }

    private companion object {
        val adds = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    }
}
