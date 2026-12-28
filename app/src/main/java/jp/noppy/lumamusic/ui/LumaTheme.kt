package jp.noppy.lumamusic.ui

import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.fonts.Font as AndroidFont
import android.graphics.fonts.FontFamily as AndroidFontFamily
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontStyle
import jp.noppy.lumamusic.R
import jp.noppy.lumamusic.data.AccentColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object LumaColors {
    val Light = Color(0xFFF5F5F7)
    val Dark = Color(0xFF101114)
}
object LumaSpacing {
    val Small = 8.dp
    val Medium = 16.dp
    val Page = 24.dp
    val Section = 32.dp
}
object LumaShapes {
    val Artwork = RoundedCornerShape(14.dp)
    val Search = RoundedCornerShape(14.dp)
    val Group = RoundedCornerShape(18.dp)
    val Sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val Dialog = RoundedCornerShape(26.dp)
    val Pill = RoundedCornerShape(50)
}
internal object LumaDock {
    val HorizontalMargin = 12.dp
    val BottomMargin = 12.dp
    val PanelGap = 10.dp
    val ListClearance = 8.dp
    const val NavigationRadius = 32
    const val MiniArtistHideAt = .84f
    const val MiniNextHideAt = .52f
}
// Fixed official faces avoid OEMs ignoring the weight axis of a variable resource font.
val AurioFontFamily = FontFamily(
    Font(R.font.noto_sans_jp_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.noto_sans_jp_medium, FontWeight.Medium, FontStyle.Normal),
    Font(R.font.noto_sans_jp_bold, FontWeight.Bold, FontStyle.Normal),
)
private val defaultTypography = Typography()
// Override every Material style: buttons/chips/dialogs must not fall back to an OEM theme font.
val LumaTypography = Typography(
    displayLarge = defaultTypography.displayLarge.copy(fontFamily = AurioFontFamily),
    displayMedium = defaultTypography.displayMedium.copy(fontFamily = AurioFontFamily),
    displaySmall = defaultTypography.displaySmall.copy(fontFamily = AurioFontFamily),
    headlineLarge = TextStyle(fontFamily = AurioFontFamily, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 42.sp, letterSpacing = (-.7).sp),
    headlineMedium = TextStyle(fontFamily = AurioFontFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp),
    headlineSmall = TextStyle(fontFamily = AurioFontFamily, fontWeight = FontWeight.Bold, fontSize = 27.sp, lineHeight = 33.sp, letterSpacing = (-.35).sp),
    titleLarge = TextStyle(fontFamily = AurioFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = AurioFontFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = defaultTypography.titleSmall.copy(fontFamily = AurioFontFamily),
    bodyLarge = TextStyle(fontFamily = AurioFontFamily, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = AurioFontFamily, fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = AurioFontFamily, fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = defaultTypography.labelLarge.copy(fontFamily = AurioFontFamily),
    labelMedium = defaultTypography.labelMedium.copy(fontFamily = AurioFontFamily),
    labelSmall = TextStyle(fontFamily = AurioFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
)

private val lightInk = Color(0xFF17171B)
private val darkInk = Color(0xFFF4F4F6)
private val lightAccent = Color(0xFF455D73)
private val darkAccent = Color(0xFFA8BED2)
private val lightOnAccent = Color.White
private val darkOnAccent = Color(0xFF14171B)
private val lightAccentContainer = Color(0xFFE8EEF3)
private val darkAccentContainer = Color(0xFF293A49)
private val lightOnAccentContainer = Color(0xFF3D5368)
private val darkOnAccentContainer = Color(0xFFE3EDF5)
private val aurioLightColors = lightColorScheme(
    primary = lightAccent, onPrimary = lightOnAccent,
    primaryContainer = lightAccentContainer, onPrimaryContainer = lightOnAccentContainer,
    secondary = lightAccent, onSecondary = lightOnAccent,
    secondaryContainer = lightAccentContainer, onSecondaryContainer = lightOnAccentContainer,
    tertiary = Color(0xFF55636A), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE3E9EC), onTertiaryContainer = lightInk,
    background = LumaColors.Light, onBackground = lightInk,
    surface = Color.White, onSurface = lightInk,
    surfaceVariant = Color(0xFFEDEDF0), onSurfaceVariant = Color(0xFF62636D),
    surfaceDim = Color(0xFFE5E5EA), surfaceBright = Color.White,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFAFB),
    surfaceContainer = Color(0xFFF0F0F3), surfaceContainerHigh = Color(0xFFEAEAEF),
    surfaceContainerHighest = Color(0xFFE4E4EA),
    outline = Color(0xFF747580), outlineVariant = Color(0xFFD8D8E0),
    inverseSurface = Color(0xFF292A30), inverseOnSurface = darkInk, inversePrimary = darkAccent,
)
private val aurioDarkColors = darkColorScheme(
    primary = darkAccent, onPrimary = darkOnAccent,
    primaryContainer = darkAccentContainer, onPrimaryContainer = darkOnAccentContainer,
    secondary = darkAccent, onSecondary = darkOnAccent,
    secondaryContainer = darkAccentContainer, onSecondaryContainer = darkOnAccentContainer,
    tertiary = Color(0xFFB6C9D0), onTertiary = Color(0xFF233137),
    tertiaryContainer = Color(0xFF334249), onTertiaryContainer = darkInk,
    background = LumaColors.Dark, onBackground = darkInk,
    surface = Color(0xFF1D1E23), onSurface = darkInk,
    surfaceVariant = Color(0xFF282A31), onSurfaceVariant = Color(0xFFB3B3BE),
    surfaceDim = LumaColors.Dark, surfaceBright = Color(0xFF3B3C44),
    surfaceContainerLowest = Color(0xFF0C0D10), surfaceContainerLow = Color(0xFF18191D),
    surfaceContainer = Color(0xFF22232A), surfaceContainerHigh = Color(0xFF2C2D34),
    surfaceContainerHighest = Color(0xFF373840),
    outline = Color(0xFF9D9EAA), outlineVariant = Color(0xFF42434C),
    inverseSurface = Color(0xFFE8E8ED), inverseOnSurface = lightInk, inversePrimary = lightAccent,
)
private val aurioMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = LumaShapes.Artwork,
    large = LumaShapes.Group,
    extraLarge = LumaShapes.Dialog,
)

private data class AccentSwatches(val light: Color, val dark: Color)

private val accentSwatches = mapOf(
    AccentColor.SLATE_BLUE to AccentSwatches(lightAccent, darkAccent),
    AccentColor.EUCALYPTUS to AccentSwatches(Color(0xFF4C6255), Color(0xFFA9C1AF)),
    AccentColor.BORDEAUX to AccentSwatches(Color(0xFF754D59), Color(0xFFD8ADB8)),
    AccentColor.SMOKY_PLUM to AccentSwatches(Color(0xFF665671), Color(0xFFC5B3D1)),
    AccentColor.ANTIQUE_BRASS to AccentSwatches(Color(0xFF6E5E40), Color(0xFFD0BD94)),
    AccentColor.ROSEWOOD to AccentSwatches(Color(0xFF76564D), Color(0xFFD4B2A5)),
)

internal fun AccentColor.swatch(dark: Boolean): Color =
    accentSwatches.getValue(this).let { if (dark) it.dark else it.light }

internal fun appColorScheme(dark: Boolean, accent: AccentColor): ColorScheme {
    val base = if (dark) aurioDarkColors else aurioLightColors
    if (accent == AccentColor.SLATE_BLUE) return base
    val primary = accent.swatch(dark)
    val container = lerp(base.surface, primary, if (dark) .24f else .13f)
    val onContainer = if (dark) lerp(primary, Color.White, .65f) else primary
    return base.copy(
        primary = primary, primaryContainer = container, onPrimaryContainer = onContainer,
        secondary = primary, secondaryContainer = container, onSecondaryContainer = onContainer,
        inversePrimary = accent.swatch(!dark), surfaceTint = primary,
    )
}

internal val LocalIvory = androidx.compose.runtime.staticCompositionLocalOf { false }
internal fun ivoryTypography(resources: Resources): Typography {
    // Compose selects Font entries by weight/style. Android's fallback chain selects per glyph.
    fun family(id: Int) = AndroidFontFamily.Builder(AndroidFont.Builder(resources, id).build()).build()
    val pen = FontFamily(
        Typeface.CustomFallbackBuilder(family(R.font.yosugara))
            .addCustomFallback(family(R.font.zen_kurenaido))
            .build()
    )
    fun TextStyle.hand(size: Int) = copy(
        fontFamily = pen, fontWeight = FontWeight.Normal,
        fontSize = size.sp, lineHeight = (size + 8).sp, letterSpacing = .9.sp,
    )
    return LumaTypography.copy(
        headlineLarge = LumaTypography.headlineLarge.hand(30),
        headlineMedium = LumaTypography.headlineMedium.hand(27),
        headlineSmall = LumaTypography.headlineSmall.hand(25),
        titleLarge = LumaTypography.titleLarge.hand(21),
        titleMedium = LumaTypography.titleMedium.copy(fontWeight = FontWeight.Normal),
        labelSmall = LumaTypography.labelSmall.copy(fontWeight = FontWeight.Normal),
    )
}

private val paper = Color(0xFFFCFAF4)
private val ink = Color(0xFF1B1A18)
private val wash = Color(0xFFF2EFE8)
internal val ivoryColors = lightColorScheme(
    background = paper, onBackground = ink, surface = paper, onSurface = ink,
    surfaceVariant = wash, onSurfaceVariant = Color(0xFF635F59), surfaceTint = ink,
    surfaceContainerLowest = paper, surfaceContainerLow = Color(0xFFF8F6F0),
    surfaceContainer = wash, surfaceContainerHigh = Color(0xFFECE9E2),
    surfaceContainerHighest = Color(0xFFE6E3DC), surfaceBright = paper, surfaceDim = wash,
    primary = ink, onPrimary = paper, primaryContainer = wash, onPrimaryContainer = ink,
    secondary = ink, onSecondary = paper, secondaryContainer = wash, onSecondaryContainer = ink,
    tertiary = ink, onTertiary = paper, tertiaryContainer = wash, onTertiaryContainer = ink,
    outline = Color(0xFF746F68), outlineVariant = Color(0xFFDAD6CE),
    inverseSurface = ink, inverseOnSurface = paper, inversePrimary = paper,
)

@Composable fun LumaTheme(
    theme: String,
    accent: AccentColor = AccentColor.SLATE_BLUE,
    ivory: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = theme == "dark" || theme == "system" && isSystemInDarkTheme()
    androidx.compose.runtime.CompositionLocalProvider(LocalIvory provides ivory) {
        MaterialTheme(
            colorScheme = if (ivory) ivoryColors else remember(dark, accent) { appColorScheme(dark, accent) },
            typography = if (ivory) {
                val resources = LocalResources.current
                remember(resources) { ivoryTypography(resources) }
            } else LumaTypography,
            shapes = aurioMaterialShapes,
            content = content,
        )
    }
}
