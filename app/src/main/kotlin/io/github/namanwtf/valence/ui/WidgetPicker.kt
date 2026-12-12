package io.github.namanwtf.valence.ui

import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.github.namanwtf.valence.data.WidgetChoice
import io.github.namanwtf.valence.data.Widgets
import io.github.namanwtf.valence.home.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The widgets the installed apps offer, grouped by app, each with its preview and its size in cells on this screen. Read
 * when the list opens, never kept: the list is short-lived and the previews are large.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetPicker(vm: HomeViewModel, onDismiss: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val choices by produceState<List<WidgetChoice>?>(null) { value = vm.widgetChoices() }
    var filter by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.fillMaxWidth()) {
            Text("Widgets", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                singleLine = true,
                placeholder = { Text("Search widgets") },
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            val all = choices
            when {
                all == null -> Box(Modifier.fillMaxWidth().height(160.dp))
                all.isEmpty() -> Text(
                    "No app on this phone offers widgets.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(24.dp),
                )
                else -> {
                    val q = filter.trim()
                    val groups = remember(all, q) {
                        all.filter { q.isEmpty() || it.appLabel.contains(q, true) || it.label.contains(q, true) }
                            // by app and profile: two apps with the same name stay apart
                            .groupBy { it.packageName to it.user }
                            .toList()
                    }
                    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
                        items(groups, key = { (k, _) -> "${k.first}#${k.second.hashCode()}" }) { (_, widgets) ->
                            AppWidgets(vm, widgets.first().appLabel, widgets)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppWidgets(vm: HomeViewModel, appLabel: String, widgets: List<WidgetChoice>) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(appLabel, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(widgets, key = { it.provider.flattenToShortString() + "#" + it.user.hashCode() }) { w -> WidgetCard(vm, w) }
        }
    }
}

@Composable
private fun WidgetCard(vm: HomeViewModel, choice: WidgetChoice) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val (cw, ch) = vm.cellSize()
    val span = remember(choice, cw, ch) { Widgets.spanFor(choice.info, cw, ch, density.density) }
    val preview by produceState<ImageBitmap?>(null, choice) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val d: Drawable? = choice.info.loadPreviewImage(context, 0) ?: choice.info.loadIcon(context, 0)
                // a preview is drawn at most 320 px wide here: never a full-size bitmap of a large preview
                d?.let { val w = it.intrinsicWidth.coerceIn(1, 320); val h = (it.intrinsicHeight.coerceAtLeast(1) * w / it.intrinsicWidth.coerceAtLeast(1)).coerceIn(1, 320); it.toBitmap(w, h).asImageBitmap() }
            }.getOrNull()
        }
    }
    Column(
        Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable { vm.pickWidget(choice) }
            .semantics { contentDescription = "${choice.label}, ${span.cols} by ${span.rows}" }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 120.dp).clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            preview?.let { Image(it, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.padding(8.dp).size(120.dp, 96.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(choice.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${span.cols} × ${span.rows}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
