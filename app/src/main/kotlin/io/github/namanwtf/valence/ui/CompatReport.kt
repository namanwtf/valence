package io.github.namanwtf.valence.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.namanwtf.valence.core.compat.CompatLine
import io.github.namanwtf.valence.core.compat.Level

/** The compatibility report: one line per topic, with a dot for how it stands and what to do, if anything. */
@Composable
fun CompatLines(lines: List<CompatLine>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        for (l in lines) {
            Row(verticalAlignment = Alignment.Top) {
                val dot = when (l.level) {
                    Level.OK -> scheme.primary
                    Level.ACTION -> scheme.error
                    Level.LIMITED -> scheme.tertiary
                    Level.INFO -> scheme.outline
                }
                Box(Modifier.padding(top = 6.dp).size(8.dp).clip(CircleShape).background(dot))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(l.topic, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                    Text(l.finding, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                    l.advice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
                }
            }
        }
    }
}

/** Shown once, the first time Valence is the home app: what works on this phone and what the phone keeps for itself. */
@Composable
fun CompatDialog(lines: List<CompatLine>, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Valence on this phone") },
        text = { CompatLines(lines, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = onDone) { Text("Got it") } },
    )
}
