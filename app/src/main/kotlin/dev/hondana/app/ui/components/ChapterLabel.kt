package dev.hondana.app.ui.components

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import dev.hondana.app.R
import dev.hondana.core.database.ChapterEntity

/** Cómo se llama un capítulo. Kavita da solo su número si el archivo no trae título. [byNumber]: que salga así siempre. */
@Composable
internal fun ChapterEntity.label(byNumber: Boolean = false): String = label(LocalResources.current, byNumber)

internal fun ChapterEntity.label(resources: Resources, byNumber: Boolean = false): String =
    if (number > 0f && (byNumber || title.trim().toFloatOrNull() == number)) resources.getString(R.string.capitulo, chapterNumber(number)) else title

/** «12» o «12.5». */
internal fun chapterNumber(number: Float): String = number.toString().removeSuffix(".0")
