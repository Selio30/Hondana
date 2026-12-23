package dev.hondana.app.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.hondana.app.R

/** Antes de quitar una serie del historial y de «Seguir leyendo», porque también se pierde su tiempo de lectura. */
@Composable
internal fun ForgetDialog(series: String, onForget: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.quitar_x_del_historial, series)) },
    text = { Text(stringResource(R.string.quitar_del_historial_detalle)) },
    confirmButton = { TextButton(onClick = { onForget(); onDismiss() }) { Text(stringResource(R.string.quitar)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancelar)) } },
)
