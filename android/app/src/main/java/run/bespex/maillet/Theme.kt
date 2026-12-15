package run.bespex.maillet

import android.view.HapticFeedbackConstants
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border

/** The colour roles of the click dummy, which follow the desktop's kit (A9). */
@Immutable
data class Palette(
    val dark: Boolean,
    val page: Color,
    val surface: Color,
    val surface2: Color,
    val surface3: Color,
    val line: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val amber: Color,
    val amberSoft: Color,
    /** "Waits for an answer": a calm blue. */
    val wait: Color,
    val waitSoft: Color,
    val ok: Color,
    val okSoft: Color,
    val onOk: Color,
    /** The alarm colour for what cannot simply be taken back, such as deleting; the kit's `--sx-danger`. */
    val danger: Color,
    val onDanger: Color,
    /** Upper and lower edge of a card: light from above, a darker rim below. */
    val edgeTop: Color,
    val edgeBottom: Color,
    val shadow: Color,
    /** The notice at the bottom, dark in both modes as in the click dummy. */
    val toast: Color,
    val onToast: Color,
    val toastAction: Color,
)

private val Light = Palette(
    dark = false,
    page = Color(0xFFECEAE3), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFF1EFEA),
    surface3 = Color(0xFFE4E2DB), line = Color(0xFFE3E0D8), ink = Color(0xFF16181C),
    muted = Color(0xFF5D6168), accent = Color(0xFF0F7F73), accentSoft = Color(0xFFDFF2EF),
    onAccent = Color(0xFFFFFFFF), amber = Color(0xFF8A5409), amberSoft = Color(0xFFFAEBD0),
    wait = Color(0xFF4A63B8), waitSoft = Color(0xFFE6EAF8),
    ok = Color(0xFF2A7748), okSoft = Color(0xFFE1F2E7), onOk = Color(0xFFFFFFFF),
    danger = Color(0xFFAF2B25), onDanger = Color(0xFFFDF9F4),
    edgeTop = Color(0xFFFFFFFF), edgeBottom = Color(0xFFD6D2C8), shadow = Color(0xFF3A3020),
    toast = Color(0xFF25272C), onToast = Color(0xFFFFFFFF), toastAction = Color(0xFF8FE0D4),
)

private val Dark = Palette(
    dark = true,
    page = Color(0xFF0B0C0F), surface = Color(0xFF1B1D22), surface2 = Color(0xFF272A31),
    surface3 = Color(0xFF33363E), line = Color(0xFF2C2F36), ink = Color(0xFFF3F2EF),
    muted = Color(0xFFA6ABB3), accent = Color(0xFF4FC3B5), accentSoft = Color(0xFF16312D),
    onAccent = Color(0xFF06201C), amber = Color(0xFFEDBD6B), amberSoft = Color(0xFF3A2F1B),
    wait = Color(0xFF8EA2F0), waitSoft = Color(0xFF1E2542),
    ok = Color(0xFF6CC58F), okSoft = Color(0xFF1D3326), onOk = Color(0xFF0B2115),
    danger = Color(0xFFE66A78), onDanger = Color(0xFF1B1E22),
    edgeTop = Color(0x1FFFFFFF), edgeBottom = Color(0x05FFFFFF), shadow = Color(0xFF000000),
    toast = Color(0xFF2A2D33), onToast = Color(0xFFFFFFFF), toastAction = Color(0xFF8FE0D4),
)

val LocalPalette = staticCompositionLocalOf { Light }

/** Whether the chosen scheme ("system", "light", "dark") is dark now. */
@Composable
fun isDark(theme: String) = when (theme) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }

/** Shortcut for the current palette. */
val mq: Palette @Composable get() = LocalPalette.current

@Composable
fun MailletTheme(theme: String = "system", content: @Composable () -> Unit) {
    val dark = isDark(theme)
    val p = if (dark) Dark else Light
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent, background = p.page, onBackground = p.ink,
        surface = p.page, onSurface = p.ink, onSurfaceVariant = p.muted,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme) {
            // Without a surface, text falls back to black and is unreadable on the dark page.
            androidx.compose.material3.Surface(color = p.page, contentColor = p.ink, content = content)
        }
    }
}

/**
 * A card that stands out from the page: a soft shadow below it (a coloured glow if [glow] is
 * given), the surface, and a rim that is lighter at the top than at the bottom ([rimTop]
 * replaces the light top, e.g. with the accent).
 */
@Composable
fun Modifier.card(
    shape: Shape,
    lift: Dp = 10.dp,
    glow: Color? = null,
    rimTop: Color? = null,
    color: Color = mq.surface,
): Modifier {
    val p = mq
    val shade = glow ?: p.shadow.copy(alpha = if (p.dark) 0.7f else 0.13f)
    return this
        .dropShadow(shape, Shadow(radius = lift * 1.6f, color = shade, offset = DpOffset(0.dp, lift / 2)))
        .clip(shape)
        .background(color)
        .border(1.dp, Brush.verticalGradient(listOf(rimTop ?: p.edgeTop, p.edgeBottom)), shape)
}

/**
 * A raised drop of [color], lit from above, with a fine light rim and a soft [glow] below: the
 * look of the "+" and of the targets of "Neu" (A35).
 */
@Composable
fun Modifier.drop(shape: Shape, color: Color, glow: Color, shade: Float = 0.18f): Modifier {
    val rim = if (mq.dark) 0.28f else 0.6f
    return this
        .dropShadow(shape, Shadow(radius = 18.dp, color = glow, offset = DpOffset(0.dp, 6.dp)))
        .clip(shape)
        .background(Brush.verticalGradient(listOf(lerp(color, Color.White, if (mq.dark) 0.12f else 0.22f), lerp(color, Color.Black, shade))))
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = rim), Color.Transparent)), shape)
}

/** The short impulse of an action that settles something: done, now, saved (A37). */
@Composable
fun rememberImpulse(): () -> Unit {
    val view = LocalView.current
    return remember(view) { { view.performHapticFeedback(HapticFeedbackConstants.CONFIRM) } }
}

/** A lighter tick for choosing: a tab, a step. */
@Composable
fun rememberTick(): () -> Unit {
    val view = LocalView.current
    return remember(view) { { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }
}

/** Gives a little under the finger and springs back when let go (A37). */
@Composable
fun Modifier.springy(source: InteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.93f else 1f, spring(dampingRatio = 0.38f, stiffness = 520f), label = "press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}
