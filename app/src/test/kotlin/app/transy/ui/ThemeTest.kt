package app.transy.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {
    private val palettes = listOf(LightPalette, DarkPalette)

    private fun assertContrast(what: String, a: Color, b: Color, limit: Float) {
        val (high, low) = listOf(a.luminance(), b.luminance()).sortedDescending()
        val ratio = (high + 0.05f) / (low + 0.05f)
        assertTrue("$what is $ratio, needs $limit", ratio >= limit)
    }

    @Test
    fun textIsReadableOnThePage() {
        for (p in palettes) for (ground in listOf(p.background, p.deep, p.pale)) {
            for ((name, color) in mapOf(
                "ink" to p.ink, "muted" to p.muted, "accent" to p.accent, "recording" to p.recording, "error" to p.error,
            )) assertContrast("$name, dark=${p.dark}", color, ground, 4.5f)
        }
    }

    @Test
    fun textIsReadableOnButtonsAndHighlights() {
        for (p in palettes) {
            assertContrast("on accent", p.onAccent, p.accent, 4.5f)
            assertContrast("on recording", p.onAccent, p.recording, 4.5f)
            assertContrast("on highlight", p.ink, p.highlight, 4.5f)
        }
    }

    /** Blur averages what is beneath, so unblurred solid colour is worse than anything that can really happen. */
    @Test
    fun wordsAndIconsAreReadableOnGlassOverAnyContent() {
        for (p in palettes) for (beneath in listOf(p.ink, p.accent, p.highlight, p.background, p.deep, p.pale)) {
            val glass = p.glassTint.compositeOver(beneath)
            assertContrast("ink on glass, dark=${p.dark}", p.ink, glass, 4.5f)
            assertContrast("accent icon on glass, dark=${p.dark}", p.accent, glass, 3f)
        }
    }

    @Test
    fun glassIsOnlyUsedWhereItIsCheap() {
        assertEquals(GlassMode.BLUR, glassMode(enabled = true, sdk = 33, lowRam = false, powerSave = false))
        assertEquals(GlassMode.SOLID, glassMode(enabled = false, sdk = 33, lowRam = false, powerSave = false))
        assertEquals(GlassMode.SOLID, glassMode(enabled = true, sdk = 32, lowRam = false, powerSave = false))
        assertEquals(GlassMode.SOLID, glassMode(enabled = true, sdk = 33, lowRam = true, powerSave = false))
        assertEquals(GlassMode.SOLID, glassMode(enabled = true, sdk = 33, lowRam = false, powerSave = true))
    }
}
