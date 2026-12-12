package io.github.namanwtf.valence.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import io.github.namanwtf.valence.data.AppInfo
import io.github.namanwtf.valence.data.MAX_APP_NAME
import io.github.namanwtf.valence.home.HomeViewModel

/**
 * Gives an app a name of the person's own, shown on the home screen, in folders, in the drawer and in search (D27).
 * Search still finds the app by Android's name. An empty name, or Reset, goes back to Android's name.
 */
@Composable
fun RenameAppDialog(vm: HomeViewModel, app: AppInfo) {
    val system = remember(app.key) { vm.systemLabel(app) }
    val renamed = app.label != system
    // the whole name selected, so typing replaces it; kept across a fold
    // a name longer than the limit starts cut to it, so the field can be edited
    val start = remember(app.key) { io.github.namanwtf.valence.data.cleanAppName(app.label) }
    val state = rememberTextFieldState(start, TextRange(0, start.length))
    fun save() = vm.rename(app, state.text.toString())
    AlertDialog(
        onDismissRequest = vm::endRename,
        title = { Text("Rename ${app.label}") },
        text = {
            // asked for here, inside the dialog's own window, once the field is part of it
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Column {
                OutlinedTextField(
                    state = state,
                    label = { Text("Name") },
                    lineLimits = TextFieldLineLimits.SingleLine,
                    inputTransformation = InputTransformation.maxLength(MAX_APP_NAME),
                    supportingText = {
                        Text(if (renamed) "Android calls it $system" else "${state.text.length} of $MAX_APP_NAME characters")
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Words),
                    onKeyboardAction = { save() },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                if (renamed) {
                    Text(
                        "Leave it empty to use Android's name again.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = ::save) { Text("Save") } },
        dismissButton = {
            Row {
                if (renamed) TextButton(onClick = { vm.rename(app, "") }) { Text("Reset") }
                TextButton(onClick = vm::endRename) { Text("Cancel") }
            }
        },
    )
}
