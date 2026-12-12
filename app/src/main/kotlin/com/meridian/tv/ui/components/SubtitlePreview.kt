package com.meridian.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.meridian.domain.model.SubtitleAppearance
import com.meridian.domain.model.SubtitleEdge
import com.meridian.tv.R
import com.meridian.tv.player.backgroundArgb
import com.meridian.tv.player.textArgb

/**
 * A line of sample subtitle drawn with [appearance], so a change can be seen before it is watched. The player
 * draws captions itself, so this is only an approximation of them.
 */
@Composable
fun SubtitlePreview(appearance: SubtitleAppearance, modifier: Modifier = Modifier) {
    val sample = stringResource(R.string.subtitle_preview_sample)
    val style = TextStyle(fontSize = (PREVIEW_TEXT_SP * appearance.size.scale).sp, fontWeight = FontWeight.SemiBold)
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(backgroundArgb(appearance.background)))
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (appearance.edge) {
            SubtitleEdge.OUTLINE -> OUTLINE_OFFSETS.forEach { (dx, dy) ->
                Text(sample, style = style, color = Color.Black, modifier = Modifier.offset(dx.dp, dy.dp))
            }
            SubtitleEdge.DROP_SHADOW -> Text(sample, style = style, color = Color.Black, modifier = Modifier.offset(2.dp, 2.dp))
            SubtitleEdge.NONE -> Unit
        }
        Text(sample, style = style, color = Color(textArgb(appearance.color)))
    }
}

private const val PREVIEW_TEXT_SP = 22f

/** Eight neighbours of the text, which together draw a solid outline around it. */
private val OUTLINE_OFFSETS = listOf(
    -1.5f to 0f, 1.5f to 0f, 0f to -1.5f, 0f to 1.5f,
    -1.5f to -1.5f, 1.5f to -1.5f, -1.5f to 1.5f, 1.5f to 1.5f,
)
