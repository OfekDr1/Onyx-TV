package com.meridian.tv.player

import android.graphics.Color
import androidx.media3.ui.CaptionStyleCompat
import com.meridian.domain.model.SubtitleAppearance
import com.meridian.domain.model.SubtitleBackground
import com.meridian.domain.model.SubtitleColor
import com.meridian.domain.model.SubtitleEdge
import com.meridian.domain.model.SubtitleSize
import kotlin.test.assertEquals
import org.junit.Test

class SubtitleStylingTest {
    @Test
    fun theDefaultsAreWhiteTextWithAnOutlineAndNoBox() {
        val defaults = SubtitleAppearance()

        assertEquals(Color.WHITE, textArgb(defaults.color))
        assertEquals(Color.TRANSPARENT, backgroundArgb(defaults.background))
        assertEquals(CaptionStyleCompat.EDGE_TYPE_OUTLINE, edgeType(defaults.edge))
        assertEquals(1.0f, defaults.size.scale)
    }

    @Test
    fun theOtherChoicesMapToTheirColoursAndEdges() {
        assertEquals(0xFFFFD54F.toInt(), textArgb(SubtitleColor.YELLOW))
        assertEquals(0x80000000.toInt(), backgroundArgb(SubtitleBackground.SEMI_TRANSPARENT))
        assertEquals(Color.BLACK, backgroundArgb(SubtitleBackground.SOLID))
        assertEquals(CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, edgeType(SubtitleEdge.DROP_SHADOW))
        assertEquals(CaptionStyleCompat.EDGE_TYPE_NONE, edgeType(SubtitleEdge.NONE))
    }

    @Test
    fun theSizesScaleTheDefaultText() {
        assertEquals(listOf(0.85f, 1.0f, 1.2f, 1.4f), SubtitleSize.entries.map { it.scale })
    }

    @Test
    fun steppingThroughASettingWrapsBackToTheFirstOption() {
        assertEquals(SubtitleSize.SMALL, SubtitleSize.EXTRA_LARGE.next())
        assertEquals(SubtitleEdge.DROP_SHADOW, SubtitleEdge.OUTLINE.next())
    }
}
