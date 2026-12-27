package dev.hondana.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.hondana.app.data.TrackRepository

/** El seguimiento propio de la app, para su distintivo. */
internal const val OWN_TRACKING = "hondana"

/** Distintivo de cada servicio de seguimiento: sus siglas sobre su color. El nombre va siempre al lado. */
@Composable
internal fun TrackerBadge(id: String, size: Dp = 40.dp) {
    val (color, letters) = when (id) {
        TrackRepository.ANILIST -> Color(0xFF02A9FF) to "AL"
        TrackRepository.MANGAUPDATES -> Color(0xFF5C6F82) to "MU"
        OWN_TRACKING -> Color(0xFF5B4FC4) to "本"
        else -> Color(0xFF2E51A2) to "MAL"
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(color).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(letters, color = Color.White, fontWeight = FontWeight.Black, fontSize = (size.value * 0.32f).sp, maxLines = 1)
    }
}
