package dev.hondana.app.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.hondana.app.R

/** Antes de quitar una serie del historial y de «Seguir leyendo», porque también se pierde su tiempo de lectura. */
@Composable
internal fun ForgetDialog(series: String, onForget: () -> Unit, onDismiss: () -> Unit) = ConfirmDialog(
    stringResource(R.string.quitar_x_del_historial, series), stringResource(R.string.quitar_del_historial_detalle), stringResource(R.string.quitar), onForget, onDismiss,
)

/** Antes de algo que no se puede deshacer. */
@Composable
internal fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancelar)) } },
)

/** Antes de borrar una cita con nota: la nota no se podría recuperar. */
@Composable
internal fun DeleteQuoteDialog(note: String, onDelete: () -> Unit, onDismiss: () -> Unit) =
    ConfirmDialog(stringResource(R.string.borrar_la_cita_y_su_nota), "«$note»", stringResource(R.string.borrar), onDelete, onDismiss)
