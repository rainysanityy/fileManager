package app.securefiles.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.securefiles.R
import app.securefiles.data.DocEntry
import app.securefiles.security.NameValidator
import app.securefiles.security.NameValidator.Problem
import java.security.MessageDigest

@Composable
private fun problemText(problem: Problem): String = stringResource(
    when (problem) {
        Problem.EMPTY -> R.string.name_empty
        Problem.TOO_LONG -> R.string.name_too_long
        Problem.RESERVED -> R.string.name_reserved
        Problem.SEPARATOR -> R.string.name_separator
        Problem.CONTROL, Problem.DECEPTIVE -> R.string.name_invisible
        Problem.FORBIDDEN_CHAR -> R.string.name_forbidden
        Problem.EDGE_WHITESPACE -> R.string.name_edges
    },
)

/** Name entry with live validation; the confirm button stays disabled for unsafe names. */
@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    val problem = NameValidator.check(value)
    // Do not shout "empty" at a field the user has not touched yet.
    val showError = problem != null && value.isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                isError = showError,
                supportingText = { problem?.takeIf { showError }?.let { Text(problemText(it)) } },
                // File names are not prose: no autocorrect silently rewriting them.
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { if (problem == null) onConfirm(value) }),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }, enabled = problem == null && value != initial) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun DeleteDialog(entries: List<DocEntry>, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.delete_title, entries.size, entries.size)) },
        text = {
            Column {
                Text(stringResource(R.string.delete_body))
                Spacer(Modifier.height(12.dp))
                for (entry in entries.take(5)) {
                    Text(
                        text = "• " + NameValidator.displaySafe(entry.name),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (entries.size > 5) Text("…", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Modal progress: the operation can only be left through its explicit cancel button. */
@Composable
fun BusyDialog(busy: Busy, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(busy.title) },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ContainedLoadingIndicator()
                Spacer(Modifier.width(16.dp))
                Text(
                    text = NameValidator.displaySafe(busy.detail),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun HashDialog(result: HashResult, onDismiss: () -> Unit) {
    var expected by remember { mutableStateOf("") }
    // Whitespace and letter case are irrelevant for a hex digest.
    val normalized = expected.filterNot { it.isWhitespace() }.lowercase()
    val verdict: Boolean? = if (normalized.isEmpty()) {
        null
    } else {
        MessageDigest.isEqual(normalized.toByteArray(), result.sha256.toByteArray())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.hash_title)) },
        text = {
            Column {
                Text(
                    text = NameValidator.displaySafe(result.name),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                // Selectable so it can be compared or copied on the user's initiative;
                // the app itself never writes to the clipboard.
                SelectionContainer {
                    Text(
                        text = result.sha256.chunked(8).chunked(4).joinToString("\n") { it.joinToString(" ") },
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(16.dp))
                // Paste the checksum published by the source to verify a download.
                OutlinedTextField(
                    value = expected,
                    onValueChange = { expected = it.take(256) },
                    label = { Text(stringResource(R.string.hash_expected_label)) },
                    singleLine = true,
                    isError = verdict == false,
                    supportingText = {
                        when (verdict) {
                            true -> Text(
                                stringResource(R.string.hash_match),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            false -> Text(stringResource(R.string.hash_mismatch))
                            null -> Unit
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                    ),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
    )
}
