package com.radafiq.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.ui.text.font.FontFamily
import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.radafiq.data.settings.AppThemeMode
import java.text.NumberFormat
import java.util.Locale

private val DarkBg = Color(0xFF000000)
private val DarkSurface = Color(0xFF121212)
private val DarkElevated = Color(0xFF1D1D1D)
private val DarkTextPrimary = Color(0xFFF7F7F7)
private val DarkTextMuted = Color(0xFFB8B8B8)

private val LightBg = Color(0xFFFFFFFF)
private val LightSurface = Color(0xFFFFFFFF)
private val LightTextPrimary = Color(0xFF141414)
private val LightTextMuted = Color(0xFF555555)

private val RadafiqLightColors = lightColorScheme(
    primary = Color(0xFF161616),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEBEBEB),
    onPrimaryContainer = Color(0xFF141414),
    secondary = Color(0xFF444444),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEEEEEE),
    onSecondaryContainer = Color(0xFF141414),
    tertiary = Color(0xFF666666),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF0F0F0),
    onTertiaryContainer = Color(0xFF262626),
    error = Color(0xFF242424),
    onError = Color.White,
    errorContainer = Color(0xFFE5E5E5),
    onErrorContainer = Color(0xFF141414),
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = Color(0xFFF4F4F4),
    onSurfaceVariant = LightTextMuted,
    surfaceContainer = Color(0xFFF4F4F4),
    surfaceContainerHigh = Color(0xFFEDEDED),
    outline = Color(0xFF737373),
    outlineVariant = Color(0xFFDCDCDC),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainerHighest = Color(0xFFE7E7E7),
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFDEDEDE),
    inverseSurface = Color(0xFF202020),
    inverseOnSurface = Color(0xFFF4F4F4),
    inversePrimary = Color(0xFFE6E6E6),
    surfaceTint = Color(0xFF161616)
)

private val RadafiqDarkColors = darkColorScheme(
    primary = Color(0xFFF1F1F1),
    onPrimary = Color(0xFF141414),
    primaryContainer = Color(0xFF2D2D2D),
    onPrimaryContainer = Color(0xFFF7F7F7),
    secondary = Color(0xFFC4C4C4),
    onSecondary = Color(0xFF141414),
    secondaryContainer = Color(0xFF292929),
    onSecondaryContainer = Color(0xFFE5E5E5),
    tertiary = Color(0xFFA8A8A8),
    onTertiary = Color(0xFF181818),
    tertiaryContainer = Color(0xFF323232),
    onTertiaryContainer = Color(0xFFEDEDED),
    error = Color(0xFFEDEDED),
    onError = Color(0xFF141414),
    errorContainer = Color(0xFF333333),
    onErrorContainer = Color(0xFFFFFFFF),
    background = DarkBg,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkElevated,
    onSurfaceVariant = DarkTextMuted,
    surfaceContainer = DarkElevated,
    surfaceContainerHigh = Color(0xFF292929),
    outline = Color(0xFF929292),
    outlineVariant = Color(0xFF363636),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = DarkSurface,
    surfaceContainerHighest = Color(0xFF343434),
    surfaceBright = Color(0xFF373737),
    surfaceDim = Color.Black,
    inverseSurface = Color(0xFFE9E9E9),
    inverseOnSurface = Color(0xFF252525),
    inversePrimary = Color(0xFF333333),
    surfaceTint = Color(0xFFF1F1F1)
)

internal val LocalRadafiqDarkTheme = staticCompositionLocalOf { true }

@Composable
fun radafiqSwitchColors() = SwitchDefaults.colors(
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    uncheckedThumbColor = MaterialTheme.colorScheme.outline,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
)

private val BaseTypography = Typography()

private fun appStyle(
    base: TextStyle,
    weight: FontWeight,
    letterSpacing: Float = 0f
): TextStyle {
    return base.copy(
        fontFamily = FontFamily.Default,
        fontWeight = weight,
        letterSpacing = letterSpacing.sp
    )
}

private val RadafiqTypography = Typography(
    displayLarge = appStyle(BaseTypography.displayLarge, FontWeight.Normal),
    displayMedium = appStyle(BaseTypography.displayMedium, FontWeight.Normal),
    displaySmall = appStyle(BaseTypography.displaySmall, FontWeight.SemiBold, -0.8f),
    headlineLarge = BaseTypography.headlineLarge.copy(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 38.sp,
        lineHeight = 42.sp, letterSpacing = (-1.5).sp
    ),
    headlineMedium = BaseTypography.headlineMedium.copy(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, letterSpacing = (-0.8).sp
    ),
    headlineSmall = BaseTypography.headlineSmall.copy(
        fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, letterSpacing = (-0.45).sp
    ),
    titleLarge = appStyle(BaseTypography.titleLarge, FontWeight.SemiBold, 0.01f),
    titleMedium = appStyle(BaseTypography.titleMedium, FontWeight.SemiBold, 0.01f),
    titleSmall = appStyle(BaseTypography.titleSmall, FontWeight.Medium, 0.01f),
    bodyLarge = appStyle(BaseTypography.bodyLarge, FontWeight.Normal),
    bodyMedium = appStyle(BaseTypography.bodyMedium, FontWeight.Normal),
    bodySmall = appStyle(BaseTypography.bodySmall, FontWeight.Normal),
    labelLarge = appStyle(BaseTypography.labelLarge, FontWeight.SemiBold, 0.02f),
    labelMedium = appStyle(BaseTypography.labelMedium, FontWeight.Medium, 0.02f),
    labelSmall = appStyle(BaseTypography.labelSmall, FontWeight.Medium, 0.03f)
)

private val RadafiqShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

private fun radafiqColors(themeMode: AppThemeMode) =
    if (themeMode == AppThemeMode.DARK) RadafiqDarkColors else RadafiqLightColors

internal fun Window.applyRadafiqAppearance(themeMode: AppThemeMode) {
    // Android composites the window background behind the content during scroll capture.
    val background = radafiqColors(themeMode).background.toArgb()
    if ((decorView.background as? ColorDrawable)?.color != background) {
        setBackgroundDrawable(ColorDrawable(background))
    }
    val controller = WindowCompat.getInsetsController(this, decorView)
    val useDarkIcons = themeMode == AppThemeMode.LIGHT
    controller.isAppearanceLightStatusBars = useDarkIcons
    controller.isAppearanceLightNavigationBars = useDarkIcons
}

@Composable
fun RadafiqTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDarkTheme = themeMode == AppThemeMode.DARK
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.applyRadafiqAppearance(themeMode)
        }
    }

    CompositionLocalProvider(LocalRadafiqDarkTheme provides useDarkTheme) {
        MaterialTheme(
            colorScheme = radafiqColors(themeMode),
            typography = RadafiqTypography,
            shapes = RadafiqShapes,
            content = content
        )
    }
}

@Composable
fun radafiqSolidBg(): Color {
    return MaterialTheme.colorScheme.background
}

@Composable
fun Modifier.radafiqScrollBackground(): Modifier {
    val bg = radafiqSolidBg()
    return this.background(bg)
}

@Composable
fun RadafiqBackground(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        content = content
    )
}

// ── Layout utilities (unchanged in structure, kept for reference) ─────────

@Composable
fun AdaptiveHeaderRow(
    modifier: Modifier = Modifier,
    breakpoint: Dp = 420.dp,
    leading: @Composable () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val stackVertically = trailing == null || maxWidth < breakpoint

        if (stackVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                leading()
                if (trailing != null) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        trailing()
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    leading()
                }
                trailing()
            }
        }
    }
}

@Composable
fun ResponsiveTwoPane(
    modifier: Modifier = Modifier,
    breakpoint: Dp = 420.dp,
    spacing: Dp = 10.dp,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        if (maxWidth < breakpoint) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing)
            ) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun PageHeader(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    AdaptiveHeaderRow(
        modifier = modifier,
        leading = {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.semantics { heading() }
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        trailing = trailing
    )
}

@Composable
fun FlowCard(
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    verticalPadding: Dp = 12.dp,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, lerp(colors.outlineVariant, accentColor, 0.12f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = verticalPadding)
        ) {
            content()
        }
    }
}

@Composable
fun HeroPanel(
    title: String,
    amountValue: Double,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val dark = LocalRadafiqDarkTheme.current
    val detailColor = Color(0xFFD0D0D0)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (dark) Color(0xFF151515) else Color.Black,
        contentColor = Color.White,
        border = if (dark) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = detailColor)
            val amountStyle = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum")
            Text(formatMoney(amountValue), style = amountStyle)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = detailColor)
            }
        }
    }
}

/**
 * Metric pill — solid surface card with a colored 3dp left accent bar.
 * Replaces old glass card with a circle dot.
 */
@Composable
fun MetricPill(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
    elevatedSurface: Boolean = false,
    transparentBackground: Boolean = false,
    compact: Boolean = false
) {
    val useDarkTheme = LocalRadafiqDarkTheme.current
    val bg = when {
        transparentBackground -> Color.Transparent
        useDarkTheme && elevatedSurface -> DarkElevated
        useDarkTheme -> DarkSurface
        else -> LightSurface
    }
    val contentPadding = if (compact) 8.dp else 12.dp
    val verticalPad = if (compact) 10.dp else 14.dp
    val labelSpacer = if (compact) 4.dp else 6.dp

    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(bg)
            .then(if (compact || transparentBackground) Modifier else Modifier.defaultMinSize(minHeight = 72.dp))
    ) {
        // Left accent bar
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp))
                .background(color)
        )
        Column(
            modifier = Modifier.padding(start = contentPadding, top = verticalPad, bottom = verticalPad, end = contentPadding + 2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(labelSpacer))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * MetricPill overload with animated count-up.
 */
@Composable
fun MetricPill(
    label: String,
    amountValue: Double,
    color: Color,
    modifier: Modifier = Modifier,
    animationKey: Any = Unit,
    elevatedSurface: Boolean = false,
    transparentBackground: Boolean = false,
    compact: Boolean = false
) {
    val useDarkTheme = LocalRadafiqDarkTheme.current
    val bg = when {
        transparentBackground -> Color.Transparent
        useDarkTheme && elevatedSurface -> DarkElevated
        useDarkTheme -> DarkSurface
        else -> LightSurface
    }
    val contentPadding = if (compact) 8.dp else 12.dp
    val verticalPad = if (compact) 10.dp else 14.dp
    val labelSpacer = if (compact) 4.dp else 6.dp
    val animatable = remember(animationKey) { Animatable(0f) }
    var hasAnimated by rememberSaveable(animationKey) { mutableStateOf(false) }
    LaunchedEffect(animationKey, amountValue) {
        if (!hasAnimated) {
            hasAnimated = true
            animatable.snapTo(0f)
            animatable.animateTo(
                targetValue = amountValue.toFloat(),
                animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing)
            )
        } else {
            animatable.snapTo(amountValue.toFloat())
        }
    }

    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(bg)
            .then(if (compact || transparentBackground) Modifier else Modifier.defaultMinSize(minHeight = 72.dp))
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp))
                .background(color)
        )
        Column(
            modifier = Modifier.padding(start = contentPadding, top = verticalPad, bottom = verticalPad, end = contentPadding + 2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(labelSpacer))
            Text(
                text = formatMoney(animatable.value.toDouble()),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun StatusBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val useDarkTheme = LocalRadafiqDarkTheme.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (useDarkTheme) color.copy(alpha = 0.14f)
                else color.copy(alpha = 0.10f)
            )
            .border(
                1.dp,
                color.copy(alpha = if (useDarkTheme) 0.25f else 0.15f),
                RoundedCornerShape(12.dp)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

@Composable
fun AccentValueRow(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * AccentValueRow overload with animated count-up.
 */
@Composable
fun AccentValueRow(
    label: String,
    amountValue: Double,
    color: Color,
    modifier: Modifier = Modifier,
    animationKey: Any = Unit
) {
    val animatable = remember(animationKey) { Animatable(0f) }
    var hasAnimated by rememberSaveable(animationKey) { mutableStateOf(false) }
    LaunchedEffect(animationKey, amountValue) {
        if (!hasAnimated) {
            hasAnimated = true
            animatable.snapTo(0f)
            animatable.animateTo(
                targetValue = amountValue.toFloat(),
                animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing)
            )
        } else {
            animatable.snapTo(amountValue.toFloat())
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = formatMoney(animatable.value.toDouble()),
            style = MaterialTheme.typography.titleMedium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun DividerSpacer(height: Dp = 14.dp) {
    Spacer(modifier = Modifier.height(height))
}

@Composable
fun EmptyState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = colors.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LedgerIconTile(Icons.AutoMirrored.Outlined.ReceiptLong)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

// ── bounceClick: press-scale micro-interaction ────────────────────────────

/**
 * Adds a subtle press animation (scale 1.0 → 0.97) using spring physics.
 * Apply to clickable FlowCards, tab items, list rows, HeroPanel, etc.
 */
@Composable
fun Modifier.bounceClick(
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (!enabled) 1f else if (isPressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "bounce"
    )
    val focusAlpha by animateFloatAsState(
        targetValue = if (isFocused) 1f else 0f,
        animationSpec = tween(200),
        label = "focus-ring-alpha"
    )

    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(
            if (enabled) {
                Modifier
                    .drawWithContent {
                        drawContent()
                        // Draw a visible focus ring for keyboard/switch accessibility
                        if (isFocused || focusAlpha > 0.01f) {
                            drawRect(
                                color = Color.White.copy(alpha = 0.25f * focusAlpha),
                                topLeft = Offset.Zero,
                                size = size,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 3.dp.toPx()
                                )
                            )
                        }
                    }
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick
                    )
            } else this
        )
}

// ── Money formatting & date utilities ─────────────────────────────────────

private fun newMoneyFormatter(): NumberFormat =
    NumberFormat.getNumberInstance(Locale.forLanguageTag("en-IN")).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }

fun formatMoney(value: Double): String = "₹${newMoneyFormatter().format(value)}"

@Composable
fun AnimatedMoney(
    value: Double,
    style: TextStyle = MaterialTheme.typography.titleSmall,
    color: Color = MaterialTheme.colorScheme.onSurface,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1,
    modifier: Modifier = Modifier,
    animationKey: Any = Unit,
    animateChanges: Boolean = false
) {
    val formatter = remember { newMoneyFormatter() }
    var displayedValue by rememberSaveable(animationKey) { mutableDoubleStateOf(0.0) }

    LaunchedEffect(animationKey, value) {
        val start = displayedValue
        if (start == value) return@LaunchedEffect

        if ((start == 0.0 || animateChanges) && start.isFinite() && value.isFinite()) {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = if (start == 0.0) 850 else 440,
                    easing = LinearOutSlowInEasing
                )
            ) { progress, _ ->
                displayedValue = start * (1.0 - progress) + value * progress
            }
        }
        displayedValue = value
    }

    val accessibleAmount = remember(value, formatter) { AnnotatedString("₹${formatter.format(value)}") }
    Text(
        text = "₹${formatter.format(displayedValue)}",
        style = style.copy(fontFeatureSettings = "tnum"),
        color = color,
        fontWeight = fontWeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.clearAndSetSemantics { text = accessibleAmount }
    )
}

fun formatDisplayDate(isoDate: String): String {
    return try {
        val d = java.time.LocalDate.parse(isoDate)
        "%02d/%02d/%04d".format(d.dayOfMonth, d.monthValue, d.year)
    } catch (_: Exception) { isoDate }
}

fun parseDisplayDate(display: String): String {
    return try {
        val parts = display.split("/")
        if (parts.size == 3) {
            java.time.LocalDate.of(parts[2].toInt(), parts[1].toInt(), parts[0].toInt()).toString()
        } else display
    } catch (_: Exception) { display }
}

@Composable
fun incomingColor(): Color = MaterialTheme.colorScheme.primary

@Composable
fun outgoingColor(): Color = MaterialTheme.colorScheme.tertiary

@Composable
fun accountAccent(accountKind: com.radafiq.data.models.AccountKind): Color {
    return when (accountKind) {
        com.radafiq.data.models.AccountKind.BANK_ACCOUNT -> incomingColor()
        com.radafiq.data.models.AccountKind.CREDIT_CARD  -> outgoingColor()
        com.radafiq.data.models.AccountKind.PERSON       -> MaterialTheme.colorScheme.secondary
    }
}

@Composable
fun warningColor(): Color = MaterialTheme.colorScheme.tertiary

@Composable
fun dangerColor(): Color = MaterialTheme.colorScheme.error

// ── Shimmer / Skeleton Loading Components ───────────────────────────────────

/**
 * Shimmer brush that animates a highlight traveling diagonally across the element.
 * Apply via [Modifier.shimmer] instead of calling this directly.
 */
@Composable
private fun shimmerBrush(): Brush {
    val useDarkTheme = LocalRadafiqDarkTheme.current
    val baseColor = if (useDarkTheme) Color(0xFF2A2A38) else Color(0xFFE8E6E0)
    val highlightColor = if (useDarkTheme) Color(0xFF353545) else Color(0xFFF2F0EC)

    val infiniteTransition = rememberInfiniteTransition(label = "shimmer")
    val translateX by infiniteTransition.animateFloat(
        initialValue = -200f,
        targetValue = 2000f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer-offset"
    )

    return Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = Offset(translateX, 0f),
        end = Offset(translateX + 300f, 300f)
    )
}

/**
 * Apply shimmer loading animation (skeleton pulse) to any component.
 * When [loading] is false, renders the [content] normally.
 */
@Composable
fun ShimmerLayout(
    loading: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    if (loading) {
        val brush = shimmerBrush()
        Box(
            modifier = modifier
                .clip(MaterialTheme.shapes.small)
                .drawWithContent {
                    drawRect(brush = brush, size = size)
                }
        )
    } else {
        content()
    }
}

/**
 * Skeleton card matching [FlowCard] layout — placeholder while data loads.
 */
@Composable
fun ShimmerCard(
    modifier: Modifier = Modifier,
    lineCount: Int = 3,
    lineHeight: Dp = 14.dp
) {
    val useDarkTheme = LocalRadafiqDarkTheme.current
    val brush = shimmerBrush()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(
            containerColor = if (useDarkTheme) DarkSurface else LightSurface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(lineCount) { index ->
                val widthFraction = when (index) {
                    0 -> 0.45f   // title width
                    1 -> 0.90f   // body width
                    else -> 0.65f // shorter line
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = widthFraction)
                        .height(lineHeight)
                        .clip(RoundedCornerShape(4.dp))
                        .drawWithContent {
                            drawRect(brush = brush, size = size)
                        }
                )
            }
        }
    }
}

/**
 * Skeleton for [MetricPill] — left accent bar with two lines of text.
 */
@Composable
fun ShimmerMetricPill(modifier: Modifier = Modifier) {
    val useDarkTheme = LocalRadafiqDarkTheme.current
    val brush = shimmerBrush()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(if (useDarkTheme) DarkSurface else LightSurface)
            .defaultMinSize(minHeight = 72.dp)
    ) {
        // Left accent bar shimmer
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp))
                .background(
                    if (useDarkTheme) Color(0xFF333344) else Color(0xFFDDD8D0)
                )
        )
        Column(
            modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 14.dp, end = 14.dp)
        ) {
            // Label line
            Box(
                modifier = Modifier
                    .width(80.dp)
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .drawWithContent {
                        drawRect(brush = brush, size = size)
                    }
            )
            Spacer(modifier = Modifier.height(10.dp))
            // Value line
            Box(
                modifier = Modifier
                    .width(120.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .drawWithContent {
                        drawRect(brush = brush, size = size)
                    }
            )
        }
    }
}

/**
 * Skeleton for [HeroPanel] — title, large amount, subtitle.
 */
@Composable
fun ShimmerHeroPanel(modifier: Modifier = Modifier) {
    val useDarkTheme = LocalRadafiqDarkTheme.current
    val brush = shimmerBrush()

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (useDarkTheme) DarkSurface else Color(0xFFEEF2FF),
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Title line
            Box(
                modifier = Modifier
                    .width(100.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .drawWithContent {
                        drawRect(brush = brush, size = size)
                    }
            )
            Spacer(modifier = Modifier.height(8.dp))
            // Large amount line
            Box(
                modifier = Modifier
                    .width(200.dp)
                    .height(36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .drawWithContent {
                        drawRect(brush = brush, size = size)
                    }
            )
            Spacer(modifier = Modifier.height(6.dp))
            // Subtitle line
            Box(
                modifier = Modifier
                    .width(170.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .drawWithContent {
                        drawRect(brush = brush, size = size)
                    }
            )
        }
    }
}

/**
 * Skeleton for [PageHeader] — title + subtitle shimmer lines.
 */
@Composable
fun ShimmerPageHeader(modifier: Modifier = Modifier) {
    val brush = shimmerBrush()
    Box(modifier = modifier.fillMaxWidth()) {
        Column {
            Box(
                modifier = Modifier
                    .width(160.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .drawWithContent {
                        drawRect(brush = brush, size = size)
                    }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction = 0.72f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .drawWithContent {
                        drawRect(brush = brush, size = size)
                    }
            )
        }
    }
}
