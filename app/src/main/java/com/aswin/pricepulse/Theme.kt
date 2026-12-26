package com.aswin.pricepulse

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Display = FontFamily(Font(R.font.archivo_black))

val ACCENTS = listOf(
    0xFFE5534B, 0xFF2EA85A, 0xFFE8A93A, 0xFFA07BE0, 0xFF4A8FEA,
    0xFFD9762A, 0xFFDB6596, 0xFF2A9FC9, 0xFF76A22E, 0xFF2AA596,
).map { Color(it) }

data class Palette(
    val bg: Color, val card: Color, val chip: Color, val line: Color, val shadow: Color,
    val text: Color, val muted: Color, val selBg: Color, val selText: Color, val accent: Color,
    val green: Color = Color(0xFF6FCF8E), val greenBg: Color = Color(0xFF1F3B2A),
    val red: Color = Color(0xFFE5736A), val redBg: Color = Color(0xFF4A2522),
    val noiseAlpha: Int,
)

private fun dark(accent: Color) = Palette(
    bg = Color(0xFF1B1915), card = Color(0xFF2A2621), chip = Color(0xFF221F1A), line = Color(0xFF9C927F),
    shadow = Color(0xCC000000), text = Color(0xFFEDE6D8), muted = Color(0xFFA39A8A),
    selBg = Color(0xFFE2DCCB), selText = Color(0xFF1C1915), accent = accent, noiseAlpha = 22,
)

private fun light(accent: Color) = Palette(
    bg = Color(0xFFF1EBDF), card = Color(0xFFFFFBF2), chip = Color(0xFFF6F0E4), line = Color(0xFF2E2A24),
    shadow = Color(0xFF2E2A24), text = Color(0xFF1C1915), muted = Color(0xFF6B6356),
    selBg = Color(0xFF2A2621), selText = Color(0xFFF4EEE2), accent = accent, noiseAlpha = 14,
)

val LocalP = staticCompositionLocalOf { dark(ACCENTS[2]) }
val P @Composable get() = LocalP.current

@Composable
fun PulseTheme(content: @Composable () -> Unit) {
    val isDark = when (Prefs.theme.value) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    val accent = ACCENTS[Prefs.accent.value.coerceIn(ACCENTS.indices)]
    val p = if (isDark) dark(accent) else light(accent)
    val scheme = (if (isDark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, onPrimary = Color(0xFF1C1915), background = p.bg, surface = p.card,
        surfaceContainerHigh = p.card, onSurface = p.text, onSurfaceVariant = p.muted, outline = p.line,
    )
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect { // dark status-bar icons on the light theme
        val window = (view.context as android.app.Activity).window
        androidx.core.view.WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = !isDark; isAppearanceLightNavigationBars = !isDark
        }
    }
    CompositionLocalProvider(LocalP provides p) { MaterialTheme(colorScheme = scheme, content = content) }
}

/** The "sticker" look: thick border plus a hard offset shadow. */
fun Modifier.chunky(bg: Color, border: Color, shadow: Color, radius: Dp = 18.dp, depth: Dp = 3.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    return drawBehind {
        val d = depth.toPx()
        drawRoundRect(shadow, topLeft = Offset(d, d), size = size, cornerRadius = CornerRadius(radius.toPx()))
    }.clip(shape).background(bg).border(2.dp, border, shape)
}

@Composable
fun Modifier.card(radius: Dp = 18.dp, bg: Color = P.card) = chunky(bg, P.line, P.shadow, radius)

/** Grainy background like paper. */
@Composable
fun Modifier.grain(): Modifier {
    val p = P
    val brush = remember(p.noiseAlpha, p.text) {
        val n = 160
        val rnd = java.util.Random(7)
        val c = if (p.noiseAlpha > 15) 0xFFFFFF else 0x000000
        val px = IntArray(n * n) { (rnd.nextInt(p.noiseAlpha) shl 24) or c }
        val bmp: ImageBitmap = android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
        ShaderBrush(ImageShader(bmp, TileMode.Repeated, TileMode.Repeated))
    }
    return background(p.bg).background(brush)
}

/** Slightly tilted section label, e.g. APPEARANCE. */
@Composable
fun Tag(text: String, modifier: Modifier = Modifier, bg: Color = P.card, fg: Color = P.text, size: Int = 12) {
    Text(
        text.uppercase(),
        modifier.rotate(-2f).chunky(bg, P.line, P.shadow, 10.dp, 2.dp).padding(horizontal = 12.dp, vertical = 5.dp),
        color = fg, fontFamily = Display, fontSize = size.sp, letterSpacing = 2.sp,
    )
}

@Composable
fun Label(text: String) = Text(text.uppercase(), color = P.muted, fontFamily = Display, fontSize = 11.sp, letterSpacing = 2.sp)
