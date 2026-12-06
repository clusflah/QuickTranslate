package com.quicktranslate.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quicktranslate.app.data.AppStore
import kotlin.math.roundToInt

private val HudDarkScheme = darkColorScheme(
    primary = Color(0xFF00E5FF),
    onPrimary = Color(0xFF031720),
    primaryContainer = Color(0xFF0B2738),
    onPrimaryContainer = Color(0xFFCCF7FF),
    secondary = Color(0xFF8B5CF6),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF1F1B3A),
    onSecondaryContainer = Color(0xFFDDD6FE),
    tertiary = Color(0xFF10B981),
    onTertiary = Color(0xFF022C22),
    background = Color(0xFF080B12),
    onBackground = Color(0xFFEFF4FB),
    surface = Color(0xFF0D1320),
    onSurface = Color(0xFFEFF4FB),
    surfaceVariant = Color(0xFF141D2E),
    onSurfaceVariant = Color(0xFF9FB0CB),
    outline = Color(0xFF3F516B),
    outlineVariant = Color(0xFF1E293B),
    error = Color(0xFFF43F5E),
)

private val HudLightScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = Color(0xFF6366F1),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = Color(0xFF1E1B4B),
    tertiary = Color(0xFF059669),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFEAEFF5),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF8FAFC),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFDFE6F0),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
    error = Color(0xFFE11D48),
)

@Immutable
data class HudExtendedColors(
    val isDark: Boolean,
    val canvasBg: Color,
    val cardSurface: Color,
    val cardSurfaceElevated: Color,
    val recessedSurface: Color,
    val cardBorder: Color,
    val accentCyan: Color,
    val accentViolet: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
)

private val DarkExtColors = HudExtendedColors(
    isDark = true,
    canvasBg = Color(0xFF080B12),
    cardSurface = Color(0xFF111827).copy(alpha = 0.86f),
    cardSurfaceElevated = Color(0xFF141E30).copy(alpha = 0.95f),
    recessedSurface = Color(0xFF0A0F1A),
    cardBorder = Color.White.copy(alpha = 0.10f),
    accentCyan = Color(0xFF00E5FF),
    accentViolet = Color(0xFF8B5CF6),
    success = Color(0xFF10B981),
    warning = Color(0xFFF59E0B),
    danger = Color(0xFFF43F5E),
)

private val LightExtColors = HudExtendedColors(
    isDark = false,
    canvasBg = Color(0xFFEAEFF5),
    cardSurface = Color(0xFFFFFFFF).copy(alpha = 0.90f),
    cardSurfaceElevated = Color(0xFFFFFFFF).copy(alpha = 0.97f),
    recessedSurface = Color(0xFFE2E8F0),
    cardBorder = Color(0xFF64748B).copy(alpha = 0.18f),
    accentCyan = Color(0xFF0284C7),
    accentViolet = Color(0xFF6366F1),
    success = Color(0xFF059669),
    warning = Color(0xFFD97706),
    danger = Color(0xFFE11D48),
)

val LocalHudColors = staticCompositionLocalOf { DarkExtColors }

@Composable
fun QuickTranslateTheme(
    forceDark: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val store = remember(context) { AppStore.get(context) }
    val cfgVer by store.configVersion.collectAsState()
    val mode = remember(cfgVer) { store.darkMode }

    val useDark = forceDark ?: when (mode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }

    val scheme = if (useDark) HudDarkScheme else HudLightScheme
    val ext = if (useDark) DarkExtColors else LightExtColors

    CompositionLocalProvider(LocalHudColors provides ext) {
        MaterialTheme(colorScheme = scheme) {
            CompositionLocalProvider(
                LocalContentColor provides scheme.onSurface,
                content = content
            )
        }
    }
}

fun Modifier.tvFocusHighlight(cornerDp: Int = 12): Modifier = composed {
    val ext = LocalHudColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    this
        .then(
            if (isFocused) {
                Modifier.border(
                    width = 1.8.dp,
                    color = ext.accentCyan,
                    shape = RoundedCornerShape(cornerDp.dp)
                )
            } else Modifier
        )
}

fun Modifier.bouncyClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    onClick: () -> Unit,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    val ext = LocalHudColors.current
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "bouncyScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (isFocused) {
                Modifier.border(1.5.dp, ext.accentCyan, RoundedCornerShape(10.dp))
            } else Modifier
        )
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
}

@Composable
fun HudBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val ext = LocalHudColors.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ext.canvasBg)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ext.accentCyan.copy(alpha = if (ext.isDark) 0.11f else 0.08f), Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.08f),
                        radius = size.width * 0.9f
                    ),
                    radius = size.width * 0.9f,
                    center = Offset(size.width * 0.15f, size.height * 0.08f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ext.accentViolet.copy(alpha = if (ext.isDark) 0.10f else 0.06f), Color.Transparent),
                        center = Offset(size.width * 0.88f, size.height * 0.28f),
                        radius = size.width * 0.8f
                    ),
                    radius = size.width * 0.8f,
                    center = Offset(size.width * 0.88f, size.height * 0.28f)
                )
            },
        content = content
    )
}

@Composable
fun HudGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 15.dp,
    highlighted: Boolean = false,
    elevated: Boolean = false,
    alphaOverride: Float? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val ext = LocalHudColors.current
    val shape = RoundedCornerShape(cornerRadius)
    val baseBg = if (elevated) ext.cardSurfaceElevated else ext.cardSurface
    val bg = if (alphaOverride != null) baseBg.copy(alpha = alphaOverride) else baseBg
    val borderBrush = if (highlighted) {
        Brush.linearGradient(
            listOf(
                ext.accentCyan.copy(alpha = 0.60f),
                ext.accentViolet.copy(alpha = 0.35f),
                ext.cardBorder,
            )
        )
    } else {
        Brush.linearGradient(
            listOf(
                ext.cardBorder.copy(alpha = if (ext.isDark) 0.20f else 0.32f),
                ext.cardBorder,
            )
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(BorderStroke(1.dp, borderBrush), shape),
        content = content
    )
}

@Composable
fun HudSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val ext = LocalHudColors.current
    val trackColor by animateColorAsState(
        targetValue = when {
            !enabled && checked -> ext.accentCyan.copy(alpha = 0.3f)
            !enabled -> ext.recessedSurface.copy(alpha = 0.6f)
            checked -> ext.accentCyan
            else -> ext.recessedSurface
        },
        label = "switchTrack"
    )
    val thumbColor = if (checked) {
        if (ext.isDark) Color(0xFF04131A) else Color.White
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val thumbBias by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy),
        label = "switchThumb"
    )

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .width(46.dp)
            .height(26.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, if (checked) ext.accentCyan else ext.cardBorder, CircleShape)
            .focusable(enabled)
            .bouncyClickable(enabled = enabled, pressedScale = 0.92f) {
                onCheckedChange(!checked)
            }
            .padding(horizontal = 3.dp)
    ) {
        val travel = 20.dp
        Box(
            modifier = Modifier
                .offset { IntOffset((travel.toPx() * thumbBias).roundToInt(), 0) }
                .size(20.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
fun HudPreferenceGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val ext = LocalHudColors.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = ext.accentCyan,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        HudGlassCard(cornerRadius = 14.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
fun HudPreferenceRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    iconTint: Color? = null,
    showDivider: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val ext = LocalHudColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.bouncyClickable(onClick = onClick) else Modifier)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(ext.recessedSurface)
                    .border(0.8.dp, ext.cardBorder, RoundedCornerShape(9.dp))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint ?: ext.accentCyan,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else if (onClick != null) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = ext.cardBorder,
                modifier = Modifier.padding(start = 60.dp, end = 14.dp)
            )
        }
    }
}
