package app.relay.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.res.painterResource
import app.relay.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class Palette(
    val lightPrimary: Color, val lightContainer: Color, val lightInk: Color,
    val darkPrimary: Color, val darkContainer: Color, val darkInk: Color,
    val lightSecondary: Color,
)

private fun c(hex: Long) = Color(hex)

private fun palette(accent: RelayAccent) = when (accent) {
    RelayAccent.VIOLET -> Palette(c(0xFF5149A9), c(0xFFE5DFFF), c(0xFF211552), c(0xFFC8BFFF), c(0xFF39317E), c(0xFF2C2268), c(0xFF5F5876))
    RelayAccent.MOSS -> Palette(c(0xFF386948), c(0xFFC7ECD0), c(0xFF123920), c(0xFFA6D1AC), c(0xFF204F32), c(0xFF12391F), c(0xFF4E6352))
    RelayAccent.CORAL -> Palette(c(0xFF91483B), c(0xFFFFDBD1), c(0xFF431107), c(0xFFFFB5A1), c(0xFF70352A), c(0xFF552219), c(0xFF755A53))
    RelayAccent.BLUE -> Palette(c(0xFF225BA5), c(0xFFD6E4FF), c(0xFF052D63), c(0xFFA7C8FF), c(0xFF154582), c(0xFF0D3365), c(0xFF505F79))
    RelayAccent.TEAL -> Palette(c(0xFF006A62), c(0xFF9CF1E4), c(0xFF00201C), c(0xFF81D5C9), c(0xFF00504A), c(0xFF003731), c(0xFF426561))
    RelayAccent.AMBER -> Palette(c(0xFF805500), c(0xFFFFDEA8), c(0xFF281900), c(0xFFF6BF65), c(0xFF624100), c(0xFF442B00), c(0xFF715C3B))
    RelayAccent.ROSE -> Palette(c(0xFF93445C), c(0xFFFFD9E4), c(0xFF3E001F), c(0xFFFFB1C8), c(0xFF753248), c(0xFF571D35), c(0xFF75565F))
    RelayAccent.SLATE -> Palette(c(0xFF4C6076), c(0xFFD5E4FF), c(0xFF0A1D30), c(0xFFB4C8E2), c(0xFF34485D), c(0xFF1E3247), c(0xFF55616E))
}

internal fun accentSwatch(accent: RelayAccent) = palette(accent).lightPrimary
internal val LocalRelayIconStyle = staticCompositionLocalOf { RelayIconStyle.TONAL }

private fun staticColors(accent: RelayAccent, dark: Boolean): androidx.compose.material3.ColorScheme {
    val p = palette(accent)
    // Tonal surfaces use a small uniform accent tint, rather than gradients or saturated cards.
    fun neutral(hex: Long) = lerp(c(hex), if (dark) p.darkPrimary else p.lightPrimary, .035f)
    return if (dark) darkColorScheme(
        primary = p.darkPrimary, onPrimary = p.darkInk,
        primaryContainer = p.darkContainer, onPrimaryContainer = p.lightContainer, inversePrimary = p.lightPrimary,
        secondary = lerp(c(0xFFCCC4D2), p.darkPrimary, .22f), onSecondary = c(0xFF332D37),
        secondaryContainer = lerp(c(0xFF403A46), p.darkPrimary, .11f), onSecondaryContainer = c(0xFFF0E5F4),
        tertiary = c(0xFF9FD4CD), onTertiary = c(0xFF003731),
        tertiaryContainer = c(0xFF174E49), onTertiaryContainer = c(0xFFBDEBE4),
        background = neutral(0xFF151517), onBackground = c(0xFFE8E7E9),
        surface = neutral(0xFF151517), onSurface = c(0xFFE8E7E9), surfaceTint = p.darkPrimary,
        surfaceDim = neutral(0xFF131315), surfaceBright = neutral(0xFF3B3B41),
        surfaceContainerLowest = neutral(0xFF0F0F11), surfaceContainerLow = neutral(0xFF1E1E23),
        surfaceContainer = neutral(0xFF25252A), surfaceContainerHigh = neutral(0xFF313137),
        surfaceContainerHighest = neutral(0xFF3D3D43),
        surfaceVariant = neutral(0xFF45424B), onSurfaceVariant = c(0xFFD0CBD4),
        outline = c(0xFFA49EA9), outlineVariant = neutral(0xFF514D58),
        inverseSurface = c(0xFFE8E7E9), inverseOnSurface = c(0xFF303035),
        error = c(0xFFFFB4AB), onError = c(0xFF690005),
        errorContainer = c(0xFF93000A), onErrorContainer = c(0xFFFFDAD6),
    ) else lightColorScheme(
        primary = p.lightPrimary, onPrimary = Color.White,
        primaryContainer = p.lightContainer, onPrimaryContainer = p.lightInk, inversePrimary = p.darkPrimary,
        secondary = p.lightSecondary, onSecondary = Color.White,
        secondaryContainer = lerp(c(0xFFEBE3EF), p.lightContainer, .4f), onSecondaryContainer = c(0xFF29222C),
        tertiary = c(0xFF216662), onTertiary = Color.White,
        tertiaryContainer = c(0xFFB8ECE5), onTertiaryContainer = c(0xFF00201E),
        background = neutral(0xFFFBFAFC), onBackground = c(0xFF1E1E22),
        surface = neutral(0xFFFBFAFC), onSurface = c(0xFF1E1E22), surfaceTint = p.lightPrimary,
        surfaceDim = neutral(0xFFDBDADF), surfaceBright = neutral(0xFFFFFBFE),
        surfaceContainerLowest = Color.White, surfaceContainerLow = neutral(0xFFF4F3F6),
        surfaceContainer = neutral(0xFFEEEDF1), surfaceContainerHigh = neutral(0xFFE8E7EB),
        surfaceContainerHighest = neutral(0xFFE1E0E5),
        surfaceVariant = neutral(0xFFE6E2EA), onSurfaceVariant = c(0xFF48444E),
        outline = c(0xFF756F7B), outlineVariant = neutral(0xFFCCC5D0),
        inverseSurface = c(0xFF303035), inverseOnSurface = c(0xFFF2F0F4),
        error = c(0xFFBA1A1A), onError = Color.White,
        errorContainer = c(0xFFFFDAD6), onErrorContainer = c(0xFF410002),
    )
}

private val relayType = Typography().let { type ->
    type.copy(
        displayMedium = type.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1.7).sp),
        headlineLarge = type.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-.9).sp),
        headlineSmall = type.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-.45).sp),
        titleLarge = type.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = type.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = type.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val relayShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(18.dp),
    medium = RoundedCornerShape(26.dp), large = RoundedCornerShape(34.dp), extraLarge = RoundedCornerShape(44.dp),
)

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
    val colors = remember(context, dark, state.accent, state.dynamicColor) {
        when {
            state.dynamicColor && Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
            state.dynamicColor && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
            else -> staticColors(state.accent, dark)
        }
    }
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), typography = relayType,
        shapes = relayShapes, content = { CompositionLocalProvider(LocalRelayIconStyle provides state.iconStyle, content = content) },
    )
}

internal enum class Glyph(val outline: Int, val tonal: Int = outline) {
    RELAY(R.drawable.relay_symbol_brand),
    MARKET(R.drawable.relay_symbol_storefront, R.drawable.relay_symbol_storefront_filled),
    LIBRARY(R.drawable.relay_symbol_apps),
    UPDATE(R.drawable.relay_symbol_sync),
    SETTINGS(R.drawable.relay_symbol_settings, R.drawable.relay_symbol_settings_filled),
    SEARCH(R.drawable.relay_symbol_search),
    PLUS(R.drawable.relay_symbol_add),
    CLOSE(R.drawable.relay_symbol_close),
    BACK(R.drawable.relay_symbol_arrow_back),
    RIGHT(R.drawable.relay_symbol_chevron_right),
    DOWN(R.drawable.relay_symbol_download),
    OPEN(R.drawable.relay_symbol_open_in_new),
    CODE(R.drawable.relay_symbol_code),
    CHECK(R.drawable.relay_symbol_check),
    WIFI(R.drawable.relay_symbol_wifi),
    PALETTE(R.drawable.relay_symbol_palette, R.drawable.relay_symbol_palette_filled),
    CLOCK(R.drawable.relay_symbol_schedule, R.drawable.relay_symbol_schedule_filled),
    BOX(R.drawable.relay_symbol_inventory_2, R.drawable.relay_symbol_inventory_2_filled),
    GIT(R.drawable.relay_symbol_account_tree, R.drawable.relay_symbol_account_tree_filled),
    ERROR(R.drawable.relay_symbol_error, R.drawable.relay_symbol_error_filled),
    INFO(R.drawable.relay_symbol_info, R.drawable.relay_symbol_info_filled),
}

@Composable
internal fun RelayGlyph(
    glyph: Glyph,
    label: String? = null,
    color: Color = LocalContentColor.current,
    modifier: Modifier = Modifier,
    size: Int = 24,
) {
    val res = if (LocalRelayIconStyle.current == RelayIconStyle.TONAL) glyph.tonal else glyph.outline
    Icon(
        painter = painterResource(res),
        contentDescription = label,
        modifier = modifier.size(size.dp),
        tint = color,
    )
}
