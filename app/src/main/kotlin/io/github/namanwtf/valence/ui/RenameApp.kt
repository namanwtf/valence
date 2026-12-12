package io.github.namanwtf.valence.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.data.MAX_APP_NAME
import io.github.namanwtf.valence.home.HomeViewModel

/**
 * Gives an app a name of the person's own, shown on the home screen, in folders, in the drawer and in search.
 * Search still finds the app by Android's name too. An empty name, or Reset, goes back to Android's name.
 */
@Composable
fun RenameAppDialog(vm: HomeViewModel, app: AppInfo) {
    val system = remember(app.key) { vm.systemLabel(app) }
    var text by rememberSaveable(app.key.toString(), stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(app.label, TextRange(0, app.label.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun save() = vm.rename(app, text.text)
    AlertDialog(
        onDismissRequest = vm::endRename,
        title = { Text("Rename app") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.text.length <= MAX_APP_NAME) text = it },
                    label = { Text("Name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Words),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                if (app.label != system) {
                    Text(
                        "Android calls it $system",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = ::save) { Text("Save") } },
        dismissButton = {
            if (app.label != system) {
                TextButton(onClick = { vm.rename(app, "") }) { Text("Reset") }
            } else {
                TextButton(onClick = vm::endRename) { Text("Cancel") }
            }
        },
    )
}
