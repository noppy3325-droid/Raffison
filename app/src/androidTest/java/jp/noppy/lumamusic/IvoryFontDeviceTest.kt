package jp.noppy.lumamusic

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.text.TextRunShaper
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import jp.noppy.lumamusic.ui.ivoryTypography
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 31) // TextRunShaper exposes the font actually used for each glyph.
class IvoryFontDeviceTest {
    @Test fun headingsAndSongTitlesKeepYosugaraAndFillMissingKanji() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resources = context.resources
        val typography = ivoryTypography(resources)
        val resolver = createFontFamilyResolver(context)
        val yosugara = Font.Builder(resources, R.font.yosugara).build().buffer
        val fallback = Font.Builder(resources, R.font.zen_kurenaido).build().buffer

        fun checkText(style: androidx.compose.ui.text.TextStyle, text: String, missing: String) {
            val paint = Paint().apply {
                typeface = resolver.resolve(style.fontFamily).value as Typeface
                textSize = 48f
            }
            val glyphs = TextRunShaper.shapeTextRun(text, 0, text.length, 0, text.length, 0f, 0f, false, paint)
            assertEquals(text.length, glyphs.glyphCount())
            text.forEachIndexed { index, char ->
                val expected = if (char in missing) fallback else yosugara
                assertEquals("Font for $char in $text", expected, glyphs.getFont(index).buffer)
            }
        }
        checkText(typography.titleLarge, "一般", "般")
        checkText(typography.headlineLarge, "検索", "索")
        checkText(typography.headlineMedium, "花の記憶", "憶")
        checkText(typography.titleLarge, "霽れを待つ", "霽")
    }
}
