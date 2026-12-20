package io.github.namanwtf.valence

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.namanwtf.valence.core.FoldPolicy
import io.github.namanwtf.valence.data.Widgets
import io.github.namanwtf.valence.ui.theme.ValenceTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Another app asks to put one of its widgets on the home screen (a weather app's "Add widget" button). Valence shows the
 * widget's preview, name and app, and adds it only when the person taps Add: to the first place with room on the screen in
 * use, at the size the widget asks for. If Valence may not add widgets yet, Android's own dialog asks first. A request for a
 * profile this phone does not have is refused at once, and a widget Android does not let Valence keep is freed again.
 *
 * Unlike [PinActivity] this is not a no-history activity: Android's dialog covers it, and its answer must come back here.
 */
class WidgetPinActivity : ComponentActivity() {
    // the id being bound while Android's dialog is open, kept across a fold or a turn; while it is set the dialog here
    // cannot be left, so the id is never left bound and unused
    private var pending by mutableStateOf<Int?>(null)

    // Add was tapped and the widget is being added: a second tap adds nothing
    private var adding by mutableStateOf(false)

    private lateinit var request: LauncherApps.PinItemRequest
    private lateinit var info: AppWidgetProviderInfo

    private val askToBind = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = pending ?: return@registerForActivityResult finish()
        pending = null
        val widgets = graph.widgets
        if (result.resultCode == Activity.RESULT_OK && widgets.info(id) != null) {
            add(id)
        } else {
            widgets.delete(id)
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // read first: an id bound under Android's dialog is freed below if the request cannot be read again
        pending = savedInstanceState?.getInt(PENDING, NONE)?.takeIf { it != NONE }
        // made again in a new process (Valence was stopped under Android's dialog): the id is this dialog's, not a leftover
        pending?.let { graph.widgets.adopt(it) }
        val apps = getSystemService(LauncherApps::class.java)
        val pin = runCatching { apps.getPinItemRequest(intent) }.getOrNull()
            ?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET }
        val widget = pin?.let { runCatching { it.getAppWidgetProviderInfo(this) }.getOrNull() }
        // only a widget of a profile this phone has (Android's own requests always are)
        val known = widget != null && runCatching { widget.profile in apps.profiles }.getOrDefault(false)
        if (pin == null || widget == null || !known || !graph.widgets.available) {
            pending?.let { graph.widgets.delete(it) }
            pending = null
            finish()
            return
        }
        request = pin
        info = widget
        // Android's dialog is open (this activity was made again under it): its answer comes to askToBind, nothing to show
        if (pending != null) return


        val look = graph.prefs.look.value
        setContent {
            ValenceTheme(look) {
                val density = resources.displayMetrics.densityDpi
                // the widget's name and its app's: another app's resources, read off the main thread
                val names by produceState<Pair<String, String?>>("" to null) {
                    value = withContext(Dispatchers.IO) {
                        val label = runCatching { widget.loadLabel(packageManager) }.getOrNull().orEmpty()
                        val appName = runCatching {
                            packageManager.getApplicationLabel(packageManager.getApplicationInfo(widget.provider.packageName, 0)).toString()
                        }.getOrNull()
                        label to appName
                    }
                }
                val (label, appName) = names
                // a short window (a cover screen, a phone on its side, large text): a smaller preview, so the words and
                // the buttons always fit
                val previewHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp / 5).coerceIn(48, 160).dp
                val busy = pending != null || adding
                val preview: ImageBitmap? by produceState<ImageBitmap?>(null) {
                    value = withContext(Dispatchers.Default) {
                        runCatching {
                            val d: Drawable? = widget.loadPreviewImage(this@WidgetPinActivity, density)
                                ?: widget.loadIcon(this@WidgetPinActivity, density)
                            d?.let { bitmapOf(it, (240 * resources.displayMetrics.density).toInt()) }
                        }.getOrNull()
                    }
                }
                AlertDialog(
                    onDismissRequest = { if (!busy) finish() },
                    icon = {
                        preview?.let {
                            Image(it, contentDescription = null, modifier = Modifier.widthIn(max = 240.dp).heightIn(max = previewHeight))
                        }
                    },
                    title = { Text("Add this widget to the home screen?") },
                    text = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(label.ifEmpty { "A widget" })
                            if (appName != null) {
                                Spacer(Modifier.height(4.dp))
                                Text("From $appName")
                            }
                        }
                    },
                    confirmButton = { TextButton(enabled = !busy, onClick = ::bind) { Text("Add") } },
                    dismissButton = { TextButton(enabled = !busy, onClick = ::finish) { Text("Cancel") } },
                )
            }
        }
    }

    /** Add was tapped: an id for the widget, bound now if Valence may add widgets, else after Android's dialog says yes. */
    private fun bind() {
        if (pending != null || adding) return
        val widgets = graph.widgets
        val id = widgets.allocate() ?: return finish()
        if (widgets.bindIfAllowed(id, info)) {
            add(id)
            return
        }
        pending = id
        val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        try {
            askToBind.launch(ask)
        } catch (e: RuntimeException) {
            Log.w("Valence", "widget bind dialog not shown: ${e.javaClass.simpleName}")
            pending = null
            widgets.delete(id)
            finish()
        }
    }

    // The widget is bound: Android is told the request is taken, then it goes on the home screen. Off the main thread and in a
    // scope of its own, so it is finished even if this dialog goes; the dialog goes at once, nothing more is asked.
    private fun add(appWidgetId: Int) {
        adding = true
        val app = applicationContext
        val request = request
        val info = info
        val screen = screenOf(this)
        val density = resources.displayMetrics.density
        adds.launch {
            val graph = app.graph
            var placed = false
            try {
                val accepted = try {
                    request.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId) })
                } catch (e: RuntimeException) {
                    Log.w("Valence", "widget pin request not accepted: ${e.javaClass.simpleName}")
                    false
                }
                if (!accepted) {
                    graph.widgets.delete(appWidgetId)
                    return@launch
                }
                val bound = graph.widgets.info(appWidgetId) ?: info
                val (w, h) = graph.widgets.cellSize(screen)
                val span = Widgets.spanFor(bound, w, h, density)
                graph.home.edit { d ->
                    graph.home.edits.addWidget(d, screen, appWidgetId, bound.provider.flattenToShortString(), graph.catalog.serialOf(bound.profile), span, null)
                }
                placed = true
                // written now: this may be the last thing the process does for a while
                graph.home.saveNow()
            } catch (e: Exception) {
                Log.w("Valence", "widget pin request not finished: ${e.javaClass.simpleName}")
                // a widget already on the home screen stays; one that never got there is freed
                if (!placed) graph.widgets.delete(appWidgetId)
            }
        }
        finish()
    }

    override fun onDestroy() {
        // gone for good with Android's dialog still open (it cannot be left from here, but the system can end it): the id
        // it was binding is freed, so no widget is left bound and unused
        if (isFinishing && !isChangingConfigurations) pending?.let { graph.widgets.delete(it) }
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(PENDING, pending ?: NONE)
    }

    private fun bitmapOf(d: Drawable, maxPx: Int): ImageBitmap {
        // a preview drawn at most as large as the dialog shows it: never a full-size image held for it
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: maxPx
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: (maxPx * 2 / 3)
        val scale = minOf(1f, maxPx.toFloat() / maxOf(w, h))
        return d.toBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1)).asImageBitmap()
    }

    companion object {
        /**
         * The home screen a request goes to: worked out from the whole display, not this dialog's window, so a dialog shown
         * over an app in split screen on the inner screen still adds to the inner layout.
         */
        fun screenOf(activity: Activity): io.github.namanwtf.valence.core.ScreenClass {
            val bounds = activity.windowManager.maximumWindowMetrics.bounds
            val density = activity.resources.displayMetrics.density
            val smallest = (minOf(bounds.width(), bounds.height()) / density).toInt()
            return FoldPolicy.screenClass(smallest)
        }

        private const val PENDING = "pending"
        private const val NONE = AppWidgetManager.INVALID_APPWIDGET_ID

        private val adds = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
