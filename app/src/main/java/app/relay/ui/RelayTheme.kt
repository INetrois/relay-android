package app.relay.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class Palette(val primary: Color, val onDark: Color, val container: Color, val ink: Color, val darkContainer: Color, val secondary: Color)
private fun c(hex: Long) = Color(hex)
private fun palette(accent: RelayAccent) = when (accent) {
    RelayAccent.VIOLET -> Palette(c(0xFF5149A9), c(0xFFC8BFFF), c(0xFFE5DFFF), c(0xFF211552), c(0xFF39317E), c(0xFF5F5876))
    RelayAccent.MOSS -> Palette(c(0xFF386948), c(0xFFA6D1AC), c(0xFFC7ECD0), c(0xFF123920), c(0xFF204F32), c(0xFF4E6352))
    RelayAccent.CORAL -> Palette(c(0xFF91483B), c(0xFFFFB5A1), c(0xFFFFDBD1), c(0xFF431107), c(0xFF70352A), c(0xFF755A53))
    RelayAccent.BLUE -> Palette(c(0xFF225BA5), c(0xFFA7C8FF), c(0xFFD6E4FF), c(0xFF052D63), c(0xFF154582), c(0xFF505F79))
}
internal fun accentSwatch(accent: RelayAccent) = palette(accent).primary
internal val LocalRelayIconStyle = staticCompositionLocalOf { RelayIconStyle.TONAL }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RelayTheme(state: RelayUiState, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (state.theme) {
        RelayThemeMode.SYSTEM -> isSystemInDarkTheme()
        RelayThemeMode.LIGHT -> false
        RelayThemeMode.DARK -> true
    }
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        (context as? Activity)?.window?.let { window ->
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    val p = palette(state.accent)
    val colors = when {
        state.dynamicColor && Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        state.dynamicColor && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary = p.onDark, onPrimary = p.ink, primaryContainer = p.darkContainer, onPrimaryContainer = p.container,
            secondary = c(0xFFC8C0D9), secondaryContainer = c(0xFF403951), onSecondaryContainer = c(0xFFECE4FF),
            tertiary = c(0xFF98D2CB), tertiaryContainer = c(0xFF004E4A), onTertiaryContainer = c(0xFFB3EEE5),
            surface = c(0xFF151517), onSurface = c(0xFFE8E7E9), background = c(0xFF151517), onBackground = c(0xFFE8E7E9),
            surfaceContainerLow = c(0xFF202024), surfaceContainer = c(0xFF26262B), surfaceContainerHigh = c(0xFF313137), surfaceContainerHighest = c(0xFF3D3D43),
            surfaceVariant = c(0xFF484454), onSurfaceVariant = c(0xFFCBC4D6), outline = c(0xFF9590A0), outlineVariant = c(0xFF484454),
        )
        else -> lightColorScheme(
            primary = p.primary, onPrimary = Color.White, primaryContainer = p.container, onPrimaryContainer = p.ink,
            secondary = p.secondary, secondaryContainer = c(0xFFE7E0F5), onSecondaryContainer = c(0xFF261F38),
            tertiary = c(0xFF216662), tertiaryContainer = c(0xFFB8ECE5), onTertiaryContainer = c(0xFF00201E),
            surface = c(0xFFFAF9FC), onSurface = c(0xFF1E1E22), background = c(0xFFFAF9FC), onBackground = c(0xFF1E1E22),
            surfaceContainerLow = c(0xFFF1F0F4), surfaceContainer = c(0xFFEBEAF0), surfaceContainerHigh = c(0xFFE5E4EA), surfaceContainerHighest = c(0xFFDAD9DF),
            surfaceVariant = c(0xFFE6DFF1), onSurfaceVariant = c(0xFF484355), outline = c(0xFF7C758A), outlineVariant = c(0xFFCCC4D8),
        )
    }
    val type = Typography()
    val typography = type.copy(
        displayMedium = type.displayMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-1.9).sp),
        headlineLarge = type.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-.9).sp),
        headlineSmall = type.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-.45).sp),
        titleLarge = type.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = type.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = type.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), typography = typography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(22.dp), large = RoundedCornerShape(30.dp), extraLarge = RoundedCornerShape(36.dp),
        ), content = { CompositionLocalProvider(LocalRelayIconStyle provides state.iconStyle, content = content) },
    )
}

internal enum class Glyph { RELAY, MARKET, LIBRARY, UPDATE, SETTINGS, SEARCH, PLUS, CLOSE, BACK, RIGHT, DOWN, OPEN, CODE, CHECK, WIFI, PALETTE, CLOCK, BOX, GIT, ERROR, INFO }
@Composable
internal fun RelayGlyph(
    glyph: Glyph,
    label: String? = null,
    color: Color = androidx.compose.material3.LocalContentColor.current,
    modifier: Modifier = Modifier,
    size: Int = 24,
) {
    Canvas(modifier.size(size.dp).then(if (label == null) Modifier else Modifier.semantics { contentDescription = label })) {
        val f = this.size.minDimension / 24f
        fun q(x: Float, y: Float) = Offset(x*f,y*f)
        val stroke=Stroke(1.75f*f, cap=StrokeCap.Round, join=StrokeJoin.Round)
        fun line(vararg coords: Float) {
            val p = Path().apply {
                moveTo(coords[0]*f,coords[1]*f)
                for (i in 2 until coords.lastIndex step 2) lineTo(coords[i]*f,coords[i+1]*f)
            }
            drawPath(p,color,style=stroke)
        }
        fun circle(x: Float,y: Float,r: Float) = drawCircle(color,r*f,q(x,y),style=stroke)
        fun rect(x:Float,y:Float,w:Float,h:Float,r:Float) = drawRoundRect(color,q(x,y),Size(w*f,h*f),CornerRadius(r*f),style=stroke)
        when(glyph){
            Glyph.RELAY -> {line(3f,15f,11f,5f,21f,5f,13f,15f,3f,15f);line(13f,15f,18f,20f);line(5f,20f,9f,20f)}
            Glyph.MARKET -> {rect(3f,3f,18f,18f,4f);line(3f,10f,21f,10f);line(10f,10f,10f,21f)}
            Glyph.LIBRARY -> {rect(4f,4f,7f,7f,1.6f);rect(13f,4f,7f,7f,1.6f);rect(4f,13f,7f,7f,1.6f);rect(13f,13f,7f,7f,1.6f)}
            Glyph.UPDATE -> {drawArc(color,205f,149f,false,q(4f,4f),Size(16*f,16*f),style=stroke);drawArc(color,25f,149f,false,q(4f,4f),Size(16*f,16*f),style=stroke);line(20f,4f,20f,9f,15f,9f);line(4f,20f,4f,15f,9f,15f)}
            Glyph.SETTINGS -> {circle(12f,12f,8.25f);circle(12f,12f,3f);line(12f,2f,12f,4f);line(12f,20f,12f,22f);line(2f,12f,4f,12f);line(20f,12f,22f,12f)}
            Glyph.SEARCH -> {circle(10.5f,10.5f,6.1f);line(15f,15f,20f,20f)}
            Glyph.PLUS -> {line(12f,5f,12f,19f);line(5f,12f,19f,12f)}
            Glyph.CLOSE -> {line(6f,6f,18f,18f);line(6f,18f,18f,6f)}
            Glyph.BACK -> {line(11f,5f,4f,12f,11f,19f);line(4f,12f,20f,12f)}
            Glyph.RIGHT -> line(9f,5f,16f,12f,9f,19f)
            Glyph.DOWN -> {line(12f,3f,12f,16f);line(7f,11f,12f,16f,17f,11f);line(4f,17f,4f,21f,20f,21f,20f,17f)}
            Glyph.OPEN -> {line(7f,17f,18f,6f);line(10f,6f,18f,6f,18f,14f)}
            Glyph.CODE -> {line(8f,7f,3f,12f,8f,17f);line(16f,7f,21f,12f,16f,17f);line(14f,5f,10f,19f)}
            Glyph.CHECK -> line(4f,12f,9f,17f,20f,6f)
            Glyph.WIFI -> {drawArc(color,222f,96f,false,q(2f,5f),Size(20*f,17*f),style=stroke);drawArc(color,224f,92f,false,q(6f,10f),Size(12*f,13*f),style=stroke);drawCircle(color,1.2f*f,q(12f,18f))}
            Glyph.PALETTE -> {circle(12f,12f,9f);listOf(q(8f,8f),q(13f,7f),q(17f,11f),q(8f,14f)).forEach{drawCircle(color,1.15f*f,it)}}
            Glyph.CLOCK -> {circle(12f,12f,9f);line(12f,7f,12f,12f,16f,14f)}
            Glyph.BOX -> {line(12f,3f,21f,8f,21f,16f,12f,21f,3f,16f,3f,8f,12f,3f);line(3f,8f,12f,13f,21f,8f);line(12f,13f,12f,21f)}
            Glyph.GIT -> {circle(6f,6f,2f);circle(6f,18f,2f);circle(18f,6f,2f);line(6f,8f,6f,16f);line(18f,8f,18f,12f,8f,16f)}
            Glyph.ERROR -> {circle(12f,12f,9f);line(12f,6f,12f,13f);drawCircle(color,1f*f,q(12f,17f))}
            Glyph.INFO -> {circle(12f,12f,9f);line(12f,11f,12f,17f);drawCircle(color,1f*f,q(12f,7f))}
        }
    }
}
