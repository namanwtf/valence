package io.github.namanwtf.valence

import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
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
import androidx.compose.runtime.collectAsState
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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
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
        val key = "${shortcut.`package`}/${shortcut.userHandle.hashCode()}/${shortcut.id}"
        // the dialog goes when its add ends, also when this activity was made again while the add ran
        lifecycleScope.launch {
            var seen = false
            inFlight.collect { now ->
                if (key in now) seen = true else if (seen) finish()
            }
        }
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
                val adding = key in inFlight.collectAsState().value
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
                        TextButton(enabled = !adding, onClick = { add(request, shortcut, label, key) }) { Text("Add") }
                    },
                    dismissButton = { TextButton(enabled = !adding, onClick = ::finish) { Text("Cancel") } },
                )
            }
        }
    }

    // off the main thread, and in a scope of its own: once Add is tapped the add is finished even if the dialog goes (Home
    // pressed, or the activity made again on a fold or a turn), so a pin Android holds is never left out of the layout
    private fun add(request: LauncherApps.PinItemRequest, shortcut: ShortcutInfo, label: String, key: String) {
        val app = applicationContext
        val screen = FoldPolicy.screenClass(resources.configuration.smallestScreenWidthDp)
        inFlight.update { it + key }
        adds.launch {
            try {
                val home = app.graph.home
                val added = home.whilePinning {
                    val accepted = try {
                        request.accept()
                    } catch (e: RuntimeException) {
                        Log.w("Valence", "pin request not accepted: ${e.javaClass.simpleName}")
                        false
                    }
                    val item = ShortcutItem("", shortcut.`package`, shortcut.id, app.graph.catalog.serialOf(shortcut.userHandle), label)
                    // only a pin Android really holds now goes on the home screen: a request another app made up holds none
                    if (accepted && app.graph.shortcuts.holds(item.packageName, item.user, item.shortcutId)) {
                        home.edit { d ->
                            // already on this screen: Android holds the pin again, nothing is added twice
                            val shown = d.items.values.any {
                                it is ShortcutItem && it.packageName == item.packageName && it.shortcutId == item.shortcutId &&
                                    it.user == item.user && d.screen(screen).shows(it.id)
                            }
                            if (shown) null else home.edits.addShortcut(d, screen, item)
                        }
                        true
                    } else {
                        if (accepted) Log.w("Valence", "pin request not held by the system: ignored")
                        false
                    }
                }
                // written now: this may be the last thing the process does for a while
                if (added) home.saveNow()
            } catch (e: Exception) {
                Log.w("Valence", "pin request not finished: ${e.javaClass.simpleName}")
            } finally {
                // every dialog showing this request goes, the one on screen now included
                inFlight.update { it - key }
            }
        }
    }

    private companion object {
        val adds = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        // the requests being added now, by app, profile and shortcut: a dialog made again while its add runs waits for it
        val inFlight = MutableStateFlow<Set<String>>(emptySet())
    }
}
