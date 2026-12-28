package dev.hondana.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.hondana.app.R
import dev.hondana.core.database.ChapterEntity

/** Cómo se llama un capítulo. Kavita da solo su número si el archivo no trae título. [byNumber]: que salga así siempre. */
@Composable
internal fun ChapterEntity.label(byNumber: Boolean = false): String =
    if (number > 0f && (byNumber || title.trim().toFloatOrNull() == number)) stringResource(R.string.capitulo, if (number % 1f == 0f) number.toInt() else number) else title
