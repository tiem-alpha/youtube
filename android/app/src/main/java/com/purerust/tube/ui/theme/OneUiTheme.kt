package com.purerust.tube.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Samsung One UI 7 / 8 Design System Tokens for PureRust Tube.
 *
 * Implements:
 * - Light Mode Soft Pastel Office Palette + Canvas (#F6F6F8) -> Focus Block (#FFFFFF)
 * - OLED True Black Dark Mode (#000000) -> Focus Block (#171719) -> Elevated (#252528)
 * - Luminous Blur glass surfaces & hairline luminous borders
 * - Squircle corner radius hierarchy & concentric nested corner calculation
 * - Soft-landing Spring physics & One UI easing curves
 */

@Immutable
data class OneUiPastelTone(
    val container: Color,
    val ink: Color,
    val ambientOrb: Color
)

/**
 * User-selectable App Theme Color presets configurable in Settings:
 * - Xanh blue (Default One UI Blue)
 * - Tím nhẹ (Soft Lavender Purple)
 * - Đỏ hồng nhẹ (Soft Rose Pink)
 * - Xám (Calm Neutral Gray)
 */
enum class OneUiThemeAccent(
    val key: String,
    val label: String,
    val swatchLight: Color,
    val swatchDark: Color
) {
    LOGO_PURPLE(
        key = "logo_purple",
        label = "Tím Neon",
        swatchLight = Color(0xFF7B1BF0),
        swatchDark = Color(0xFF8D33FF)
    ),
    BLUE(
        key = "blue",
        label = "Xanh blue",
        swatchLight = Color(0xFF0381FE),
        swatchDark = Color(0xFF3E9EFF)
    ),
    SOFT_PURPLE(
        key = "soft_purple",
        label = "Tím nhẹ",
        swatchLight = Color(0xFF7E64D8),
        swatchDark = Color(0xFF9B82F3)
    ),
    SOFT_ROSE(
        key = "soft_rose",
        label = "Đỏ hồng nhẹ",
        swatchLight = Color(0xFFD95B7A),
        swatchDark = Color(0xFFE87692)
    ),
    GRAY(
        key = "gray",
        label = "Xám",
        swatchLight = Color(0xFF5C616B),
        swatchDark = Color(0xFF989DA6)
    );

    companion object {
        fun fromKey(key: String?): OneUiThemeAccent =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: LOGO_PURPLE
    }
}

@Immutable
data class OneUiColorTokens(
    val isDark: Boolean,
    val themeAccent: OneUiThemeAccent = OneUiThemeAccent.LOGO_PURPLE,
    val canvas: Color,
    val focusBlock: Color,
    val elevated: Color,
    val controlSubtle: Color,
    val pressedOverlay: Color,
    val dividerSubtle: Color,
    val scrimOverlay: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val success: Color,
    val warning: Color,
    val destructive: Color,
    val glassSurface: Color,
    val glassPopupSurface: Color,
    val glassBorder: Color,
    val hairlineBorder: Color,
    val switchOffTrack: Color,
    // 5 Soft Pastel Office Tints (Light) / Muted Dark Pastel Tints (OLED Dark)
    val pastelYellow: OneUiPastelTone,
    val pastelPink: OneUiPastelTone,
    val pastelBlue: OneUiPastelTone,
    val pastelMint: OneUiPastelTone,
    val pastelLavender: OneUiPastelTone,
    // Galaxy AI / Mini-Player Accent Gradient endpoints
    val galaxyAiStart: Color,
    val galaxyAiMid: Color,
    val galaxyAiEnd: Color,
    // Theme-aligned Viewing Area ambient glow orbs
    val themeAmbientOrb1: Color,
    val themeAmbientOrb2: Color,
    val themeAmbientOrb3: Color
) {
    fun pastelForTag(tag: String): OneUiPastelTone = when (tag.lowercase()) {
        "yellow", "butter", "notes", "amber" -> pastelYellow
        "pink", "blush", "rose", "health" -> pastelPink
        "blue", "mist", "focus", "work" -> pastelBlue
        "mint", "sage", "green", "calm" -> pastelMint
        "lavender", "purple", "ai", "chill" -> pastelLavender
        else -> pastelBlue
    }

    val galaxyAiBrush: Brush
        get() = Brush.linearGradient(
            colors = listOf(galaxyAiStart, galaxyAiMid, galaxyAiEnd)
        )

    val galaxyAiCardBrush: Brush
        get() = if (isDark) {
            Brush.linearGradient(
                colors = listOf(
                    Color(0xFF1D192B), // Soft Lavender dark muted
                    Color(0xFF141E2B), // Mist Blue dark muted
                    Color(0xFF13231B)  // Mint Sage dark muted hint
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color(0xFFF2EEFF), // Soft Lavender
                    Color(0xFFEAF3FF), // Mist Blue
                    Color(0xFFE8F6EE)  // Mint Sage
                )
            )
        }
}

val LightOneUiColors = OneUiColorTokens(
    isDark = false,
    canvas = Color(0xFFF6F6F8),
    focusBlock = Color(0xFFFFFFFF),
    elevated = Color(0xFFFFFFFF),
    controlSubtle = Color(0xFFEAECEF),
    pressedOverlay = Color(0x0F000000),
    dividerSubtle = Color(0x14000000),
    scrimOverlay = Color(0x59000000),
    textPrimary = Color(0xFF101114),
    textSecondary = Color(0xFF636366),
    textTertiary = Color(0xFF8E8E93),
    accent = Color(0xFF0381FE),
    accentSoft = Color(0x1F0381FE),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF19A957),
    warning = Color(0xFFE88B00),
    destructive = Color(0xFFD93025),
    glassSurface = Color(0xCCFDFDFE),
    glassPopupSurface = Color(0xDDFCFCFE),
    glassBorder = Color(0xA6FFFFFF),
    hairlineBorder = Color(0x14000000),
    switchOffTrack = Color(0xFFB8B8BC),
    pastelYellow = OneUiPastelTone(
        container = Color(0xFFFFF6DB),
        ink = Color(0xFFB87D00),
        ambientOrb = Color(0xFFFFF2C2)
    ),
    pastelPink = OneUiPastelTone(
        container = Color(0xFFFDECEF),
        ink = Color(0xFFCC4B6E),
        ambientOrb = Color(0xFFFDE2E8)
    ),
    pastelBlue = OneUiPastelTone(
        container = Color(0xFFEAF3FF),
        ink = Color(0xFF226BD6),
        ambientOrb = Color(0xFFDCEBFF)
    ),
    pastelMint = OneUiPastelTone(
        container = Color(0xFFE8F6EE),
        ink = Color(0xFF1F824D),
        ambientOrb = Color(0xFFD9F5E6)
    ),
    pastelLavender = OneUiPastelTone(
        container = Color(0xFFF2EEFF),
        ink = Color(0xFF684FD1),
        ambientOrb = Color(0xFFEAE3FF)
    ),
    galaxyAiStart = Color(0xFF4B8BFF),
    galaxyAiMid = Color(0xFF7C5CFF),
    galaxyAiEnd = Color(0xFF24C4B8),
    themeAmbientOrb1 = Color(0xFFDCEBFF),
    themeAmbientOrb2 = Color(0xFFEAE3FF),
    themeAmbientOrb3 = Color(0xFFD9F5E6)
)

val DarkOneUiColors = OneUiColorTokens(
    isDark = true,
    canvas = Color(0xFF000000),         // True OLED Black
    focusBlock = Color(0xFF171719),     // One UI Dark Focus Block
    elevated = Color(0xFF252528),       // Elevated Sheet / Dialog
    controlSubtle = Color(0xFF2C2C2F),  // Subtle Pills / Search / Chips
    pressedOverlay = Color(0x1AFFFFFF),
    dividerSubtle = Color(0x1CFFFFFF),
    scrimOverlay = Color(0x99000000),
    textPrimary = Color(0xFFFAFAFA),
    textSecondary = Color(0xFFA3A3A8),
    textTertiary = Color(0xFF727278),
    accent = Color(0xFF3E9EFF),
    accentSoft = Color(0x2E3E9EFF),
    onAccent = Color(0xFFFFFFFF),
    success = Color(0xFF34C770),
    warning = Color(0xFFFFA726),
    destructive = Color(0xFFFF5C5C),
    glassSurface = Color(0xCC1C1C20),
    glassPopupSurface = Color(0xE0242428),
    glassBorder = Color(0x1FFFFFFF),    // rgba(255,255,255,0.12)
    hairlineBorder = Color(0x1FFFFFFF), // rgba(255,255,255,0.12)
    switchOffTrack = Color(0xFF525256),
    pastelYellow = OneUiPastelTone(
        container = Color(0xFF241F14),
        ink = Color(0xFFF2C96B),
        ambientOrb = Color(0xFF3D3117)
    ),
    pastelPink = OneUiPastelTone(
        container = Color(0xFF26181D),
        ink = Color(0xFFF28CA8),
        ambientOrb = Color(0xFF421E2A)
    ),
    pastelBlue = OneUiPastelTone(
        container = Color(0xFF141E2B),
        ink = Color(0xFF79B6FF),
        ambientOrb = Color(0xFF19304E)
    ),
    pastelMint = OneUiPastelTone(
        container = Color(0xFF13231B),
        ink = Color(0xFF6AD49B),
        ambientOrb = Color(0xFF163B29)
    ),
    pastelLavender = OneUiPastelTone(
        container = Color(0xFF1D192B),
        ink = Color(0xFFB39DFF),
        ambientOrb = Color(0xFF2E244F)
    ),
    galaxyAiStart = Color(0xFF5FA0FF),
    galaxyAiMid = Color(0xFF967BFF),
    galaxyAiEnd = Color(0xFF3BD8CC),
    themeAmbientOrb1 = Color(0xFF19304E),
    themeAmbientOrb2 = Color(0xFF2E244F),
    themeAmbientOrb3 = Color(0xFF163B29)
)

fun OneUiColorTokens.withThemeAccent(themeAccent: OneUiThemeAccent): OneUiColorTokens = when (themeAccent) {
    OneUiThemeAccent.BLUE -> copy(themeAccent = OneUiThemeAccent.BLUE)
    OneUiThemeAccent.SOFT_PURPLE -> if (isDark) {
        copy(
            themeAccent = OneUiThemeAccent.SOFT_PURPLE,
            accent = Color(0xFF9B82F3),
            accentSoft = Color(0x2E9B82F3),
            onAccent = Color(0xFF141022),
            galaxyAiStart = Color(0xFF9B82F3),
            galaxyAiMid = Color(0xFFB59DFF),
            galaxyAiEnd = Color(0xFF7F6BE0),
            themeAmbientOrb1 = Color(0xFF2E2252),
            themeAmbientOrb2 = Color(0xFF3B285C),
            themeAmbientOrb3 = Color(0xFF221E3D)
        )
    } else {
        copy(
            themeAccent = OneUiThemeAccent.SOFT_PURPLE,
            accent = Color(0xFF7E64D8),
            accentSoft = Color(0x1F7E64D8),
            onAccent = Color(0xFFFFFFFF),
            galaxyAiStart = Color(0xFF7E64D8),
            galaxyAiMid = Color(0xFF9E84F2),
            galaxyAiEnd = Color(0xFF6B53C7),
            themeAmbientOrb1 = Color(0xFFE9E0FF),
            themeAmbientOrb2 = Color(0xFFF3ECFF),
            themeAmbientOrb3 = Color(0xFFE5EAFF)
        )
    }
    OneUiThemeAccent.LOGO_PURPLE -> if (isDark) {
        copy(
            themeAccent = OneUiThemeAccent.LOGO_PURPLE,
            accent = Color(0xFF8D33FF),
            accentSoft = Color(0x2E8D33FF),
            onAccent = Color(0xFFFFFFFF),
            galaxyAiStart = Color(0xFF801CF6),
            galaxyAiMid = Color(0xFFA64DFF),
            galaxyAiEnd = Color(0xFF5A04C9),
            themeAmbientOrb1 = Color(0xFF320A63),
            themeAmbientOrb2 = Color(0xFF230648),
            themeAmbientOrb3 = Color(0xFF190436)
        )
    } else {
        copy(
            themeAccent = OneUiThemeAccent.LOGO_PURPLE,
            accent = Color(0xFF7B1BF0),
            accentSoft = Color(0x1F7B1BF0),
            onAccent = Color(0xFFFFFFFF),
            galaxyAiStart = Color(0xFF801CF6),
            galaxyAiMid = Color(0xFFA044FF),
            galaxyAiEnd = Color(0xFF5E0ED4),
            themeAmbientOrb1 = Color(0xFFE7D4FF),
            themeAmbientOrb2 = Color(0xFFF0E3FF),
            themeAmbientOrb3 = Color(0xFFDCC8FF)
        )
    }
    OneUiThemeAccent.SOFT_ROSE -> if (isDark) {
        copy(
            themeAccent = OneUiThemeAccent.SOFT_ROSE,
            accent = Color(0xFFE87692),
            accentSoft = Color(0x2EE87692),
            onAccent = Color(0xFF220E14),
            galaxyAiStart = Color(0xFFE87692),
            galaxyAiMid = Color(0xFFF296AD),
            galaxyAiEnd = Color(0xFFD45F7D),
            themeAmbientOrb1 = Color(0xFF471E2B),
            themeAmbientOrb2 = Color(0xFF3A1A26),
            themeAmbientOrb3 = Color(0xFF301B22)
        )
    } else {
        copy(
            themeAccent = OneUiThemeAccent.SOFT_ROSE,
            accent = Color(0xFFD95B7A),
            accentSoft = Color(0x1FD95B7A),
            onAccent = Color(0xFFFFFFFF),
            galaxyAiStart = Color(0xFFD95B7A),
            galaxyAiMid = Color(0xFFEC7C98),
            galaxyAiEnd = Color(0xFFC84B6A),
            themeAmbientOrb1 = Color(0xFFFDE0E8),
            themeAmbientOrb2 = Color(0xFFFCE8EE),
            themeAmbientOrb3 = Color(0xFFFFECE9)
        )
    }
    OneUiThemeAccent.GRAY -> if (isDark) {
        copy(
            themeAccent = OneUiThemeAccent.GRAY,
            accent = Color(0xFF989DA6),
            accentSoft = Color(0x2E989DA6),
            onAccent = Color(0xFF111214),
            galaxyAiStart = Color(0xFF7A7F88),
            galaxyAiMid = Color(0xFF989DA6),
            galaxyAiEnd = Color(0xFF5D616A),
            themeAmbientOrb1 = Color(0xFF25262A),
            themeAmbientOrb2 = Color(0xFF1D1E22),
            themeAmbientOrb3 = Color(0xFF191A1E)
        )
    } else {
        copy(
            themeAccent = OneUiThemeAccent.GRAY,
            accent = Color(0xFF5C616B),
            accentSoft = Color(0x1F5C616B),
            onAccent = Color(0xFFFFFFFF),
            galaxyAiStart = Color(0xFF5C616B),
            galaxyAiMid = Color(0xFF787E8A),
            galaxyAiEnd = Color(0xFF494D56),
            themeAmbientOrb1 = Color(0xFFE5E7EC),
            themeAmbientOrb2 = Color(0xFFECEEF2),
            themeAmbientOrb3 = Color(0xFFDFE2E8)
        )
    }
}

/**
 * Samsung One UI Corner Radius Scale & Concentric Radius Helper.
 */
object OneUiRadii {
    val Sheet: Dp = 28.dp
    val FocusBlock: Dp = 26.dp
    val Card: Dp = 20.dp
    val Control: Dp = 16.dp
    val InnerConcentric: Dp = 14.dp // max(8dp, 26dp - 12dp)
    val Small: Dp = 8.dp
    val Pill: Dp = 9999.dp

    fun concentric(outerRadius: Dp = FocusBlock, innerPadding: Dp = 12.dp): Dp {
        val computed = outerRadius - innerPadding
        return if (computed < 8.dp) 8.dp else computed
    }
}

object OneUiShapes {
    val SheetTop = RoundedCornerShape(topStart = OneUiRadii.Sheet, topEnd = OneUiRadii.Sheet)
    val Dialog = RoundedCornerShape(OneUiRadii.Sheet)
    val FocusBlock = RoundedCornerShape(OneUiRadii.FocusBlock)
    val Card = RoundedCornerShape(OneUiRadii.Card)
    val Control = RoundedCornerShape(OneUiRadii.Control)
    val Inner = RoundedCornerShape(OneUiRadii.InnerConcentric)
    val Small = RoundedCornerShape(OneUiRadii.Small)
    val Pill = RoundedCornerShape(50)
}

/**
 * Samsung One UI Spacing & Ergonomic Grid (4dp base).
 */
object OneUiDimens {
    val ScreenHorizontalMargin: Dp = 18.dp
    val FocusBlockGap: Dp = 14.dp
    val FocusBlockPaddingHorizontal: Dp = 20.dp
    val FocusBlockPaddingVertical: Dp = 14.dp
    val InsetDividerHorizontal: Dp = 20.dp
    val MinTouchTarget: Dp = 48.dp
    val AppBarExpandedHeight: Dp = 240.dp
    val AppBarCollapsedHeight: Dp = 56.dp
    val FloatingNavHeight: Dp = 62.dp
    val NowBarHeight: Dp = 56.dp
    val SearchBarHeight: Dp = 50.dp
    val GoToTopSize: Dp = 46.dp
}

/**
 * Samsung One UI Soft-Landing Spring Physics & Easing Curves.
 */
object OneUiMotion {
    val OneUiPressSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.88f,
        stiffness = 480f
    )

    val OneUiSheetSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.86f,
        stiffness = 320f
    )

    val OneUiSheetDpSpring: SpringSpec<Dp> = spring(
        dampingRatio = 0.86f,
        stiffness = 320f
    )

    val StandardEasing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
    val DecelerateEasing = CubicBezierEasing(0.17f, 0.17f, 0.0f, 1.0f)
    val AccelerateEasing = CubicBezierEasing(0.4f, 0.0f, 1.0f, 1.0f)
    val PressEasing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)

    const val PressDurationMs = 100
    const val UiDurationMs = 260
    const val ScreenDurationMs = 340
}

val OneUiTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.6).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 23.sp,
        letterSpacing = (-0.1).sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.15.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.15.sp
    )
)

val LocalOneUiColors = staticCompositionLocalOf { LightOneUiColors }

object OneUiThemeTokens {
    val colors: OneUiColorTokens
        @Composable
        get() = LocalOneUiColors.current
}

@Composable
fun OneUiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themeAccent: OneUiThemeAccent = OneUiThemeAccent.LOGO_PURPLE,
    content: @Composable () -> Unit
) {
    val tokens = (if (darkTheme) DarkOneUiColors else LightOneUiColors).withThemeAccent(themeAccent)

    val materialColorScheme = if (darkTheme) {
        darkColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.onAccent,
            primaryContainer = tokens.pastelBlue.container,
            onPrimaryContainer = tokens.pastelBlue.ink,
            secondary = tokens.pastelLavender.ink,
            secondaryContainer = tokens.pastelLavender.container,
            tertiary = tokens.pastelMint.ink,
            tertiaryContainer = tokens.pastelMint.container,
            background = tokens.canvas,
            onBackground = tokens.textPrimary,
            surface = tokens.focusBlock,
            onSurface = tokens.textPrimary,
            surfaceVariant = tokens.elevated,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.dividerSubtle,
            error = tokens.destructive
        )
    } else {
        lightColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.onAccent,
            primaryContainer = tokens.pastelBlue.container,
            onPrimaryContainer = tokens.pastelBlue.ink,
            secondary = tokens.pastelLavender.ink,
            secondaryContainer = tokens.pastelLavender.container,
            tertiary = tokens.pastelMint.ink,
            tertiaryContainer = tokens.pastelMint.container,
            background = tokens.canvas,
            onBackground = tokens.textPrimary,
            surface = tokens.focusBlock,
            onSurface = tokens.textPrimary,
            surfaceVariant = tokens.controlSubtle,
            onSurfaceVariant = tokens.textSecondary,
            outline = tokens.dividerSubtle,
            error = tokens.destructive
        )
    }

    val materialShapes = Shapes(
        extraSmall = OneUiShapes.Small,
        small = OneUiShapes.Inner,
        medium = OneUiShapes.Card,
        large = OneUiShapes.FocusBlock,
        extraLarge = OneUiShapes.Dialog
    )

    CompositionLocalProvider(LocalOneUiColors provides tokens) {
        MaterialTheme(
            colorScheme = materialColorScheme,
            typography = OneUiTypography,
            shapes = materialShapes,
            content = content
        )
    }
}
