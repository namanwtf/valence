package io.github.namanwtf.valence.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

/** The home screen's root. A first, minimal version: the full home, drawer and Now screen are built on top of it. */
@Composable
fun HomeRoot(isDefaultHome: () -> Boolean, onMakeDefault: () -> Unit) {
    var isDefault by remember { mutableStateOf(true) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { isDefault = isDefaultHome() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .semantics { contentDescription = "Valence home" },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Valence", style = MaterialTheme.typography.displaySmall, color = Color.White)
            if (!isDefault) {
                FilledTonalButton(onClick = onMakeDefault, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Make Valence your home app")
                }
            }
        }
    }
}
