package org.bop.dictation.ui.design

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.isSystemInDarkTheme
import android.app.Activity
import android.content.Context
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.em
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue

object LiquidGlassShapes {
    val Xs = RoundedCornerShape(4.dp)
    val Sm = RoundedCornerShape(8.dp)
    val Md = RoundedCornerShape(12.dp)
    val Lg = RoundedCornerShape(16.dp)
    val Xl = RoundedCornerShape(20.dp)
    val Xxl = RoundedCornerShape(22.dp)
    val Xxxl = RoundedCornerShape(26.dp)
    val Pill = RoundedCornerShape(999.dp)
    val Circle = CircleShape
}

enum class AppearanceMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }
enum class AccentTheme(val label: String, val lightColor: Color, val darkColor: Color) {
    CORAL("Terracotta", Color(0xFFA95C49), Color(0xFFE39079)),
    OCEAN("Slate Blue", Color(0xFF52798A), Color(0xFF93BCCA)),
    VIOLET("Plum", Color(0xFF6F617D), Color(0xFFB9A7CA))
}

data class AppAppearance(val mode: AppearanceMode = AppearanceMode.SYSTEM, val accent: AccentTheme = AccentTheme.CORAL)

object AppAppearanceSettings {
    private val appearanceState = mutableStateOf(AppAppearance())
    val current: AppAppearance get() = appearanceState.value

    fun initialize(context: Context) {
        val prefs = context.getSharedPreferences("bop_appearance", Context.MODE_PRIVATE)
        appearanceState.value = AppAppearance(
            mode = AppearanceMode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: AppearanceMode.SYSTEM,
            accent = AccentTheme.entries.firstOrNull { it.name == prefs.getString("accent", null) } ?: AccentTheme.CORAL
        )
    }

    fun update(context: Context, appearance: AppAppearance) {
        appearanceState.value = appearance
        context.getSharedPreferences("bop_appearance", Context.MODE_PRIVATE).edit()
            .putString("mode", appearance.mode.name)
            .putString("accent", appearance.accent.name)
            .apply()
        val dark = appearance.mode == AppearanceMode.DARK ||
            (appearance.mode == AppearanceMode.SYSTEM &&
                (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
        (context as? Activity)?.window?.let { window ->
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    fun isDark(systemDark: Boolean): Boolean = when (current.mode) {
        AppearanceMode.SYSTEM -> systemDark
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
    }
}

object LiquidGlassColors {
    private val dark: Boolean get() = AppAppearanceSettings.current.mode.let { mode ->
        when (mode) {
            AppearanceMode.DARK -> true
            AppearanceMode.LIGHT -> false
            AppearanceMode.SYSTEM -> systemNight
        }
    }
    private var systemNight = false
    private val accent: AccentTheme get() = AppAppearanceSettings.current.accent

    fun setSystemNight(value: Boolean) { systemNight = value }

    private val primaryLight: Color get() = accent.lightColor
    private val primaryDark: Color get() = accent.darkColor
    private val primaryOn: Color get() = if (dark) Color(0xFF17110F) else Color.White

    // Signature Frosted Glass Pill Surfaces (Matching the Voice Keyboard Pill)
    val FrostedGlassPillBackground: Color get() = if (dark) Color(0xDC1A1D24) else Color(0xECFFFFFF)
    val FrostedGlassPillSurface: Color get() = if (dark) Color(0x18FFFFFF) else Color(0x70FFFFFF)
    val FrostedGlassPillSurfaceStrong: Color get() = if (dark) Color(0x24FFFFFF) else Color(0x90FFFFFF)

    // Specular Light Gradient Borders (Refractive Glass Highlight Edge)
    val SpecularBorderBrush: Brush get() = if (dark) {
        Brush.verticalGradient(
            listOf(
                Color(0x60FFFFFF),
                Color(0x18FFFFFF),
                Color(0x06FFFFFF)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0xC0FFFFFF),
                Color(0x50E2E8F0),
                Color(0x20CBD5E1)
            )
        )
    }

    val SubtleSpecularBorderBrush: Brush get() = if (dark) {
        Brush.verticalGradient(
            listOf(
                Color(0x35FFFFFF),
                Color(0x14FFFFFF),
                Color(0x04FFFFFF)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                Color(0x90FFFFFF),
                Color(0x35E2E8F0),
                Color(0x15CBD5E1)
            )
        )
    }

    val AuraGradientBrush: Brush get() = Brush.horizontalGradient(
        listOf(
            Color(0xFF38BDF8), // Cyan
            Color(0xFF818CF8), // Indigo
            Color(0xFFC084FC), // Violet
            Color(0xFFF472B6)  // Pink
        )
    )

    // Surface Layers - Smoked Obsidian Glass (Dark) / Translucent Porcelain Glass (Light)
    val SurfaceBase: Color get() = if (dark) Color(0xFF0C0E14) else Color(0xFFF4F6FA)
    val SurfaceElevated: Color get() = if (dark) Color(0xEE161922) else Color(0xF5FFFFFF)
    val SurfaceOverlay: Color get() = if (dark) Color(0xF21A1E29) else Color(0xF2F8FAFC)
    val SurfaceCard: Color get() = if (dark) Color(0xDC1A1D26) else Color(0xEAFFFFFF)
    val SurfaceHighlight: Color get() = if (dark) Color(0xDC262B38) else Color(0xFFF1F5F9)
    val SurfaceGlass: Color get() = if (dark) Color(0x1CFFFFFF) else Color(0x50FFFFFF)
    val SurfaceGlassStrong: Color get() = if (dark) Color(0x28FFFFFF) else Color(0x75FFFFFF)
    val SurfaceGlassSubtle: Color get() = if (dark) Color(0x12FFFFFF) else Color(0x30FFFFFF)
    val GlassHighlight: Color get() = if (dark) Color(0x60FFFFFF) else Color.White
    val GlassHighlightStrong: Color get() = if (dark) Color(0x80FFFFFF) else Color.White
    val GlassBorder: Color get() = if (dark) Color(0x28FFFFFF) else Color(0x60D1D5DB)
    val GlassBorderStrong: Color get() = if (dark) Color(0x45FFFFFF) else Color(0x909CA3AF)
    val GlassBorderSubtle: Color get() = if (dark) Color(0x18FFFFFF) else Color(0x35E5E7EB)
    val BorderPrimary: Color get() = if (dark) Color(0x24FFFFFF) else Color(0x40CBD5E1)
    val BorderSecondary: Color get() = if (dark) Color(0x14FFFFFF) else Color(0x25E2E8F0)
    val OnGlassPrimary: Color get() = if (dark) Color(0xFFF3F5F9) else Color(0xFF0F172A)
    val OnGlassSecondary: Color get() = if (dark) Color(0xFFB4BAC7) else Color(0xFF475569)
    val OnGlassTertiary: Color get() = if (dark) Color(0xFF868E9F) else Color(0xFF64748B)
    val OnGlassDisabled: Color get() = if (dark) Color(0xFF5A6273) else Color(0xFF94A3B8)
    val OnGlassInverse: Color get() = Color.White
    val AccentPrimary: Color get() = if (dark) primaryDark else primaryLight
    val AccentPrimaryOn: Color get() = primaryOn
    val AccentSecondary: Color get() = if (dark) Color(0xFFF0B66F) else Color(0xFFE4A05A)
    val AccentSecondaryOn: Color get() = if (dark) Color(0xFF20160B) else Color(0xFF19231F)
    val AccentSuccess: Color get() = if (dark) Color(0xFF68C49B) else Color(0xFF28765E)
    val AccentSuccessOn: Color get() = if (dark) Color(0xFF0F2119) else Color.White
    val AccentInfo: Color get() = if (dark) Color(0xFF74C2DD) else Color(0xFF39758C)
    val AccentInfoOn: Color get() = if (dark) Color(0xFF102129) else Color.White
    val AccentWarning: Color get() = if (dark) Color(0xFFF1B967) else Color(0xFFA96916)
    val AccentWarningOn: Color get() = if (dark) Color(0xFF251A08) else Color.White
    val AccentError: Color get() = if (dark) Color(0xFFFF8A7D) else Color(0xFFB33F36)
    val AccentErrorOn: Color get() = if (dark) Color(0xFF2C100D) else Color.White
    val AccentOrange: Color get() = AccentPrimary
    val AccentOrangeOn: Color get() = AccentPrimaryOn
    val AccentAmber: Color get() = AccentSecondary
    val AccentAmberOn: Color get() = AccentSecondaryOn
    val AccentGreen: Color get() = AccentSuccess
    val AccentGreenOn: Color get() = AccentSuccessOn
    val AccentCyan: Color get() = AccentInfo
    val AccentCyanOn: Color get() = AccentInfoOn
    val AccentRed: Color get() = AccentError
    val AccentRedOn: Color get() = AccentErrorOn
    val ShadowAmbient: Color get() = if (dark) Color(0x40000000) else Color(0x0A0F172A)
    val ShadowKey: Color get() = if (dark) Color(0x50000000) else Color(0x140F172A)
    val ShadowLifted: Color get() = if (dark) Color(0x65000000) else Color(0x1E0F172A)
}

object LiquidGlassTypography {
    @Stable val DisplaySmall = androidx.compose.ui.text.TextStyle(
        fontSize = 28.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        lineHeight = 36.sp,
        letterSpacing = (-0.01f).em,
        color = Color.Unspecified
    )
    @Stable val HeadlineLarge = androidx.compose.ui.text.TextStyle(
        fontSize = 24.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        lineHeight = 32.sp,
        letterSpacing = 0.0f.em,
        color = Color.Unspecified
    )
    @Stable val HeadlineSmall = androidx.compose.ui.text.TextStyle(
        fontSize = 20.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        lineHeight = 28.sp,
        letterSpacing = 0.0f.em,
        color = Color.Unspecified
    )
    @Stable val TitleLarge = androidx.compose.ui.text.TextStyle(
        fontSize = 18.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        lineHeight = 24.sp,
        letterSpacing = 0.0f.em,
        color = Color.Unspecified
    )
    @Stable val TitleMedium = androidx.compose.ui.text.TextStyle(
        fontSize = 16.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        lineHeight = 22.sp,
        letterSpacing = 0.01f.em,
        color = Color.Unspecified
    )
    @Stable val BodyLarge = androidx.compose.ui.text.TextStyle(
        fontSize = 16.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
        lineHeight = 24.sp,
        letterSpacing = 0.01f.em,
        color = Color.Unspecified
    )
    @Stable val BodyMedium = androidx.compose.ui.text.TextStyle(
        fontSize = 14.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
        lineHeight = 20.sp,
        letterSpacing = 0.01f.em,
        color = Color.Unspecified
    )
    @Stable val BodySmall = androidx.compose.ui.text.TextStyle(
        fontSize = 13.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Normal,
        lineHeight = 18.sp,
        letterSpacing = 0.02f.em,
        color = Color.Unspecified
    )
    @Stable val LabelLarge = androidx.compose.ui.text.TextStyle(
        fontSize = 14.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
        lineHeight = 20.sp,
        letterSpacing = 0.01f.em,
        color = Color.Unspecified
    )
    @Stable val LabelMedium = androidx.compose.ui.text.TextStyle(
        fontSize = 12.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
        lineHeight = 16.sp,
        letterSpacing = 0.02f.em,
        color = Color.Unspecified
    )
    @Stable val LabelSmall = androidx.compose.ui.text.TextStyle(
        fontSize = 11.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
        lineHeight = 14.sp,
        letterSpacing = 0.03f.em,
        color = Color.Unspecified
    )
}

object LiquidGlassSpacing {
    val Xxs = 2.dp
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
    val Xxl = 32.dp
}

/** Lets setting cards share one frosted panel without drawing nested card borders. */
val LocalGroupedGlassContent = compositionLocalOf { false }

@Composable
fun LiquidGlassTheme(
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    LiquidGlassColors.setSystemNight(systemDark)
    val dark = AppAppearanceSettings.isDark(systemDark)
    val scheme = if (dark) darkColorScheme(
        primary = LiquidGlassColors.AccentPrimary,
        onPrimary = LiquidGlassColors.AccentPrimaryOn,
        secondary = LiquidGlassColors.AccentSecondary,
        onSecondary = LiquidGlassColors.AccentSecondaryOn,
        tertiary = LiquidGlassColors.AccentInfo,
        onTertiary = LiquidGlassColors.AccentInfoOn,
        background = LiquidGlassColors.SurfaceBase,
        onBackground = LiquidGlassColors.OnGlassPrimary,
        surface = LiquidGlassColors.SurfaceElevated,
        onSurface = LiquidGlassColors.OnGlassPrimary,
        surfaceVariant = LiquidGlassColors.SurfaceCard,
        onSurfaceVariant = LiquidGlassColors.OnGlassSecondary,
        outline = LiquidGlassColors.BorderPrimary,
        outlineVariant = LiquidGlassColors.BorderSecondary,
        error = LiquidGlassColors.AccentError,
        onError = LiquidGlassColors.AccentErrorOn
    ) else lightColorScheme(
        primary = LiquidGlassColors.AccentPrimary,
        onPrimary = LiquidGlassColors.AccentPrimaryOn,
        secondary = LiquidGlassColors.AccentSecondary,
        onSecondary = LiquidGlassColors.AccentSecondaryOn,
        tertiary = LiquidGlassColors.AccentInfo,
        onTertiary = LiquidGlassColors.AccentInfoOn,
        background = LiquidGlassColors.SurfaceBase,
        onBackground = LiquidGlassColors.OnGlassPrimary,
        surface = LiquidGlassColors.SurfaceElevated,
        onSurface = LiquidGlassColors.OnGlassPrimary,
        surfaceVariant = LiquidGlassColors.SurfaceCard,
        onSurfaceVariant = LiquidGlassColors.OnGlassSecondary,
        outline = LiquidGlassColors.BorderPrimary,
        outlineVariant = LiquidGlassColors.BorderSecondary,
        error = LiquidGlassColors.AccentError,
        onError = LiquidGlassColors.AccentErrorOn
    )
    MaterialTheme(
        colorScheme = scheme,
        content = content
    )
}

@Composable
fun Modifier.glassPressable(
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    pressedScale: Float = 0.97f
): Modifier {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = tween(durationMillis = 160, easing = LinearOutSlowInEasing),
        label = "glassScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

fun Modifier.horizontalFadingEdges(
    scrollState: ScrollState,
    fadeLength: Dp = 24.dp
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fadePx = fadeLength.toPx()
        val width = size.width
        if (width <= 0f || fadePx <= 0f) return@drawWithContent

        val hasScrollBounds = scrollState.maxValue > 0 && scrollState.maxValue != Int.MAX_VALUE
        if (!hasScrollBounds) return@drawWithContent

        val canScrollLeft = scrollState.value > 0
        val canScrollRight = scrollState.value < scrollState.maxValue

        if (!canScrollLeft && !canScrollRight) return@drawWithContent

        val colorStops = mutableListOf<Pair<Float, Color>>()
        if (canScrollLeft) {
            val leftStop = (fadePx / width).coerceIn(0.01f, 0.4f)
            colorStops.add(0f to Color.Transparent)
            colorStops.add(leftStop to Color.Black)
        } else {
            colorStops.add(0f to Color.Black)
        }

        if (canScrollRight) {
            val rightStop = (1f - (fadePx / width)).coerceIn(0.6f, 0.99f)
            colorStops.add(rightStop to Color.Black)
            colorStops.add(1f to Color.Transparent)
        } else {
            colorStops.add(1f to Color.Black)
        }

        drawRect(
            brush = Brush.horizontalGradient(*colorStops.toTypedArray()),
            blendMode = BlendMode.DstIn
        )
    }

@Composable
fun GlassSurface(
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    shape: androidx.compose.ui.graphics.Shape = LiquidGlassShapes.Xxl,
    tint: Color = Color.Unspecified,
    border: Boolean = true,
    content: @Composable () -> Unit
) {
    val actualTint = if (tint == Color.Unspecified) LiquidGlassColors.SurfaceGlass else tint
    androidx.compose.material3.Surface(
        modifier = modifier,
        shape = shape,
        color = actualTint,
        border = if (border) androidx.compose.foundation.BorderStroke(0.6.dp, LiquidGlassColors.SubtleSpecularBorderBrush) else null,
        content = content
    )
}

enum class GlassBadgeVariant { Default, Success, Warning, Error, Info, Neutral }

@Composable
fun GlassBadge(
    text: String,
    modifier: Modifier = Modifier,
    variant: GlassBadgeVariant = GlassBadgeVariant.Default
) {
    val colors = when (variant) {
        GlassBadgeVariant.Success -> Pair(LiquidGlassColors.SurfaceGlass.copy(alpha = 0.3f), LiquidGlassColors.AccentGreen)
        GlassBadgeVariant.Warning -> Pair(LiquidGlassColors.SurfaceGlass.copy(alpha = 0.3f), LiquidGlassColors.AccentAmber)
        GlassBadgeVariant.Error -> Pair(LiquidGlassColors.SurfaceGlass.copy(alpha = 0.3f), LiquidGlassColors.AccentRed)
        GlassBadgeVariant.Info -> Pair(LiquidGlassColors.SurfaceGlass.copy(alpha = 0.3f), LiquidGlassColors.AccentCyan)
        GlassBadgeVariant.Neutral -> Pair(LiquidGlassColors.SurfaceElevated, LiquidGlassColors.OnGlassPrimary)
        GlassBadgeVariant.Default -> Pair(LiquidGlassColors.SurfaceGlass, LiquidGlassColors.OnGlassSecondary)
    }
    Surface(
        modifier = modifier.padding(horizontal = 2.dp, vertical = 1.dp),
        shape = LiquidGlassShapes.Pill,
        color = colors.first,
        border = BorderStroke(0.5.dp, colors.second.copy(alpha = 0.4f)),
        content = {
            androidx.compose.material3.Text(
                text = text,
                style = LiquidGlassTypography.LabelSmall.copy(
                    color = colors.second,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    fontSize = 10.sp,
                    letterSpacing = 0.04.sp
                ),
                maxLines = 1,
                softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    )
}

enum class GlassButtonVariant { Primary, Secondary, Outline, Ghost, Destructive, Success, Info }

@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: GlassButtonVariant = GlassButtonVariant.Primary,
    shape: Shape = LiquidGlassShapes.Pill,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    val containerColor = when (variant) {
        GlassButtonVariant.Primary -> LiquidGlassColors.AccentPrimary
        GlassButtonVariant.Secondary -> LiquidGlassColors.SurfaceGlassStrong
        GlassButtonVariant.Outline -> Color.Transparent
        GlassButtonVariant.Ghost -> Color.Transparent
        GlassButtonVariant.Destructive -> LiquidGlassColors.AccentError
        GlassButtonVariant.Success -> LiquidGlassColors.AccentSuccess
        GlassButtonVariant.Info -> LiquidGlassColors.AccentInfo
    }
    val contentColor = when (variant) {
        GlassButtonVariant.Primary -> LiquidGlassColors.AccentPrimaryOn
        GlassButtonVariant.Secondary -> LiquidGlassColors.OnGlassPrimary
        GlassButtonVariant.Outline -> LiquidGlassColors.OnGlassPrimary
        GlassButtonVariant.Ghost -> LiquidGlassColors.OnGlassSecondary
        GlassButtonVariant.Destructive -> LiquidGlassColors.AccentErrorOn
        GlassButtonVariant.Success -> LiquidGlassColors.AccentSuccessOn
        GlassButtonVariant.Info -> LiquidGlassColors.AccentInfoOn
    }
    val borderStroke = when (variant) {
        GlassButtonVariant.Outline -> BorderStroke(0.85.dp, LiquidGlassColors.SpecularBorderBrush)
        GlassButtonVariant.Primary -> BorderStroke(0.85.dp, LiquidGlassColors.SpecularBorderBrush)
        GlassButtonVariant.Secondary -> BorderStroke(0.75.dp, LiquidGlassColors.SubtleSpecularBorderBrush)
        else -> null
    }
    val alpha = if (enabled) 1f else 0.45f
    val containerAlpha = if (variant == GlassButtonVariant.Outline || variant == GlassButtonVariant.Ghost) {
        0f
    } else if (variant == GlassButtonVariant.Primary || variant == GlassButtonVariant.Destructive || variant == GlassButtonVariant.Success) {
        alpha
    } else {
        containerColor.alpha * alpha
    }
    androidx.compose.material3.Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .glassPressable(),
        shape = shape,
        color = containerColor.copy(alpha = containerAlpha),
        contentColor = contentColor.copy(alpha = alpha),
        border = borderStroke,
        shadowElevation = if (variant == GlassButtonVariant.Primary && enabled) 4.dp else 0.dp,
        content = {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides contentColor.copy(alpha = alpha)
            ) {
                Row(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(contentPadding)
                ) {
                    androidx.compose.material3.ProvideTextStyle(
                        value = LiquidGlassTypography.LabelLarge.copy(
                            color = contentColor.copy(alpha = alpha),
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                        ),
                        content = { content() }
                    )
                }
            }
        }
    )
}

enum class GlassChipVariant { Default, Success, Warning, Error, Info }

@Composable
fun GlassChip(
    label: String,
    modifier: Modifier = Modifier,
    variant: GlassChipVariant = GlassChipVariant.Default,
    selected: Boolean = false,
    enabled: Boolean = true
) {
    val baseColor = when (variant) {
        GlassChipVariant.Success -> LiquidGlassColors.AccentGreen
        GlassChipVariant.Warning -> LiquidGlassColors.AccentAmber
        GlassChipVariant.Error -> LiquidGlassColors.AccentRed
        GlassChipVariant.Info -> LiquidGlassColors.AccentCyan
        GlassChipVariant.Default -> LiquidGlassColors.OnGlassSecondary
    }
    val selectedTextColor = when (variant) {
        GlassChipVariant.Success -> LiquidGlassColors.AccentSuccessOn
        GlassChipVariant.Warning -> LiquidGlassColors.AccentWarningOn
        GlassChipVariant.Error -> LiquidGlassColors.AccentErrorOn
        GlassChipVariant.Info -> LiquidGlassColors.AccentInfoOn
        GlassChipVariant.Default -> LiquidGlassColors.AccentPrimaryOn
    }
    Surface(
        modifier = modifier
            .clip(LiquidGlassShapes.Pill)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .glassPressable(),
        shape = LiquidGlassShapes.Pill,
        color = if (selected) baseColor else LiquidGlassColors.SurfaceGlass.copy(alpha = 0.3f),
        border = BorderStroke(0.5.dp, if (selected) baseColor.copy(alpha = 0.6f) else LiquidGlassColors.GlassBorder.copy(alpha = 0.3f)),
        content = {
            androidx.compose.material3.Text(
                text = label,
                style = LiquidGlassTypography.LabelMedium,
                color = if (selected) selectedTextColor else LiquidGlassColors.OnGlassSecondary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    )
}

@Composable
fun GlassDivider(
    modifier: Modifier = Modifier,
    horizontal: Boolean = true,
    thickness: Dp = 0.5.dp
) {
    if (horizontal) {
        Surface(
            modifier = modifier.fillMaxWidth().height(thickness),
            color = LiquidGlassColors.GlassBorder,
            shape = LiquidGlassShapes.Sm,
            content = {}
        )
    } else {
        Surface(
            modifier = modifier.width(thickness).fillMaxHeight(),
            color = LiquidGlassColors.GlassBorder,
            shape = LiquidGlassShapes.Sm,
            content = {}
        )
    }
}

enum class GlassSwitchVariant { Default }

@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = LiquidGlassColors.AccentPrimaryOn,
            checkedTrackColor = LiquidGlassColors.AccentPrimary,
            checkedBorderColor = LiquidGlassColors.AccentPrimary,
            uncheckedThumbColor = LiquidGlassColors.OnGlassSecondary,
            uncheckedTrackColor = LiquidGlassColors.SurfaceGlassSubtle,
            uncheckedBorderColor = LiquidGlassColors.BorderPrimary,
            disabledCheckedThumbColor = LiquidGlassColors.OnGlassDisabled,
            disabledCheckedTrackColor = LiquidGlassColors.SurfaceGlassStrong,
            disabledUncheckedThumbColor = LiquidGlassColors.OnGlassDisabled,
            disabledUncheckedTrackColor = LiquidGlassColors.SurfaceGlassSubtle
        )
    )
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = LiquidGlassShapes.Xxl,
    tint: Color = Color.Unspecified,
    elevated: Boolean = false,
    content: @Composable () -> Unit
) {
    val actualTint = if (tint == Color.Unspecified) LiquidGlassColors.SurfaceCard else tint
    val elevation = if (elevated) 8.dp else 4.dp
    val groupedContent = LocalGroupedGlassContent.current
    Surface(
        modifier = modifier
            .then(if (groupedContent) Modifier else Modifier.shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = LiquidGlassColors.ShadowAmbient,
                spotColor = LiquidGlassColors.ShadowKey
            )),
        shape = shape,
        color = if (groupedContent) Color.Transparent else actualTint,
        border = if (groupedContent) null else BorderStroke(0.85.dp, LiquidGlassColors.SpecularBorderBrush),
        content = content
    )
}

@Composable
fun GlassWaveformBars(
    amplitude: Float,
    modifier: Modifier = Modifier,
    barCount: Int = 5,
    barWidth: Dp = 3.5.dp,
    maxHeight: Dp = 26.dp,
    color: Color = LiquidGlassColors.AccentPrimary
) {
    androidx.compose.foundation.layout.Row(
        modifier = modifier
            .height(maxHeight)
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        (0 until barCount).forEach { index ->
            val multiplier = when (index % 5) {
                0 -> 0.9f
                1 -> 1.4f
                2 -> 1.8f
                3 -> 1.3f
                else -> 0.8f
            }
            val targetHeight = (amplitude.coerceIn(0f, 1f) * maxHeight.value * 3f * multiplier)
                .coerceIn(4f, maxHeight.value)
            val animatedHeightState = androidx.compose.animation.core.animateFloatAsState(
                targetValue = targetHeight,
                animationSpec = tween(durationMillis = 100, easing = FastOutSlowInEasing),
                label = "waveBar"
            )
            val animatedHeight = animatedHeightState.value
            val barScaleY = (animatedHeight / maxHeight.value).coerceIn(4f / maxHeight.value, 1f)
            Surface(
                modifier = Modifier
                    .width(barWidth)
                    .height(maxHeight)
                    .graphicsLayer(scaleY = barScaleY)
                    .clip(RoundedCornerShape(2.dp)),
                shape = RoundedCornerShape(2.dp),
                color = color,
                content = {}
            )
        }
    }
}

@Composable
fun GlassLinearProgress(
    progress: Float,
    modifier: Modifier = Modifier,
    trackColor: Color = LiquidGlassColors.SurfaceGlassSubtle,
    indicatorColor: Color = LiquidGlassColors.AccentPrimary,
    height: Dp = 4.dp
) {
    val safeProgress = if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f)
    Surface(
        modifier = modifier.fillMaxWidth().height(height),
        shape = LiquidGlassShapes.Pill,
        color = trackColor,
        content = {
            if (safeProgress > 0f) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(safeProgress)
                        .fillMaxHeight(),
                    shape = LiquidGlassShapes.Pill,
                    color = indicatorColor,
                    content = {}
                )
            }
        }
    )
}
