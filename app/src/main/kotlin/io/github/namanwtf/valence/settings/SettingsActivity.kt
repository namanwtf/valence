package io.github.namanwtf.valence.settings

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.namanwtf.valence.BuildConfig
import io.github.namanwtf.valence.core.ScreenClass
import io.github.namanwtf.valence.data.IconShape
import io.github.namanwtf.valence.core.compat.Compat
import io.github.namanwtf.valence.graph
import io.github.namanwtf.valence.home.PhoneCheck
import io.github.namanwtf.valence.ui.CompatLines
import io.github.namanwtf.valence.ui.theme.ValenceTheme

/** Valence's settings: how the home screen looks, what the gestures do, hidden apps, the Now page, and what Valence never does. */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ValenceTheme { SettingsScreen(onBack = ::finish) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val graph = context.graph
    val look by graph.prefs.look.collectAsStateWithLifecycle()
    val doc by graph.home.doc.collectAsStateWithLifecycle()
    val apps by graph.catalog.apps.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    fun update(change: (io.github.namanwtf.valence.data.Look) -> io.github.namanwtf.valence.data.Look) = graph.prefs.update(change)

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeTopAppBar(title = { Text("Home settings") }, scrollBehavior = scroll) },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item { Section("Icons") }
            item {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                    Text("Shape", style = MaterialTheme.typography.bodyLarge)
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((shape, name) in listOf(IconShape.SYSTEM to "Phone's", IconShape.CIRCLE to "Circle", IconShape.SQUIRCLE to "Squircle", IconShape.ROUNDED_SQUARE to "Square")) {
                            FilterChip(selected = look.iconShape == shape, onClick = { update { it.copy(iconShape = shape) } }, label = { Text(name) })
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 33) {
                item {
                    Toggle("Themed icons", "Icons in the wallpaper's colours, for apps that offer it", look.themedIcons) { v -> update { it.copy(themedIcons = v) } }
                }
            }
            item { Toggle("Labels on the home screen", null, look.showLabels) { v -> update { it.copy(showLabels = v) } } }
            item {
                var size by remember(look.iconSizePercent) { mutableFloatStateOf(look.iconSizePercent.toFloat()) }
                Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                    Text("Icon size: ${size.toInt()}%", style = MaterialTheme.typography.bodyLarge)
                    Slider(
                        value = size, onValueChange = { size = it }, valueRange = 80f..120f, steps = 7,
                        onValueChangeFinished = { update { it.copy(iconSizePercent = size.toInt()) } },
                    )
                }
            }

            item { Section("Layout") }
            item {
                Toggle(
                    "Same layout on both screens",
                    "Folded and unfolded follow each other: what you change on one appears on the other. Off, each screen has its own.",
                    doc.linked,
                ) { v -> graph.home.edit { d -> graph.home.edits.setLinked(d, v, source = ScreenClass.COVER) } }
            }

            item { Section("Gestures") }
            item { Toggle("Swipe down for notifications", null, look.swipeDownForNotifications) { v -> update { it.copy(swipeDownForNotifications = v) } } }

            item { Section("Now") }
            item {
                Toggle(
                    "Now page",
                    "A page left of home with what needs you: replies owed, follow-ups, travel. It needs Engram, the Cosmos memory app; Valence itself reads nothing.",
                    look.nowPage,
                ) { v -> update { it.copy(nowPage = v) } }
            }
            if (BuildConfig.BUILD_TYPE != "release") {
                item { Toggle("Sample cards (test build)", "Shows made-up cards, to try the Now page without Engram", look.demoCards) { v -> update { it.copy(demoCards = v) } } }
            }

            val hidden = apps.filter { it.key.toString() in look.hiddenApps }
            item { Section("Hidden apps") }
            if (hidden.isEmpty()) {
                item { Note("None. Long-press an app in the drawer to hide it.") }
            } else {
                items(hidden, key = { it.key.toString() }) { app ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(app.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        TextButton(onClick = { update { it.copy(hiddenApps = it.hiddenApps - app.key.toString()) } }) { Text("Show") }
                    }
                }
            }

            item { Section("This phone") }
            item {
                val facts by PhoneCheck.facts.collectAsStateWithLifecycle()
                val f = facts
                if (f == null) Note("Open the home screen once, then come back: the check reads what the home screen sees.")
                else CompatLines(Compat.report(f), Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            }

            item { Section("Privacy") }
            item {
                Note(
                    "Valence has no internet permission: nothing it knows can leave the phone. It shows no ads, has no analytics and " +
                        "no crash reporting, and does no work while you are not looking at it. Version ${BuildConfig.VERSION_NAME}.",
                )
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Column {
        HorizontalDivider(Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        Text(title, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp))
    }
}

@Composable
private fun Note(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
}

@Composable
private fun Toggle(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(16.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
