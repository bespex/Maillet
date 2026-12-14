package run.bespex.maillet

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * The empty inbox: a postage stamp with today's postmark and a saying, on festivals and in the core of summer and winter one from
 * somewhere in the world with a sentence of knowledge. The app speaks here, so the text is in the sans of the titles (A12).
 * [animate]: the stamp appears and the postmark comes down on it; else all is at rest.
 */
@Composable
fun EmptyInbox(m: Moment?, animate: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (m != null) Stamp(m.icon, animate)
        val text = m?.text() ?: listOf(stringResource(R.string.all_decided))
        Text(text[0], fontWeight = FontWeight.Light, fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.3).sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 26.dp))
        text.getOrNull(1)?.let { Text(it, fontSize = 17.sp, lineHeight = 24.sp, letterSpacing = 0.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp)) }
        m?.place()?.let {
            Text(it.uppercase(), color = mq.accent, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 22.dp))
        }
        m?.fact()?.let {
            Text(it, color = mq.muted, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp).widthIn(max = 300.dp))
        }
    }
}

/** The stamp's edge for a sheet of 140 x 160, one tooth every 10; the same drawing as on the desktop. */
private val EDGE = "M0 0" + "h2a3 3 0 0 0 6 0h2".repeat(14) + "v2a3 3 0 0 0 0 6v2".repeat(16) + "h-2a3 3 0 0 0 -6 0h-2".repeat(14) + "v-2a3 3 0 0 0 0 -6v-2".repeat(16) + "z"
private val WAVES = listOf(28, 36, 44, 52).joinToString("") { "M61 ${it}q6 -5 12 0t12 0t12 0t12 0" }

private fun path(d: String): Path = PathParser().parsePathString(d).toPath()

@Composable
private fun Stamp(icon: List<String>, animate: Boolean) {
    val show = remember { Animatable(if (animate) 0f else 1f) }
    val mark = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (animate) { show.animateTo(1f, tween(300)); mark.animateTo(1f, tween(220, delayMillis = 50, easing = FastOutLinearInEasing)) }
    }
    val edge = remember { path(EDGE) }
    val waves = remember { path(WAVES) }
    val motif = remember(icon) { icon.map(::path) }
    val paper = mq.surface; val field = mq.accentSoft; val accent = mq.accent
    val ink = mq.ink.copy(alpha = 0.5f); val shadow = mq.shadow
    val today = remember { LocalDate.now() }
    val measurer = rememberTextMeasurer()
    // The date is part of the drawing, so it keeps its size whatever the text size of the phone is.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val style = TextStyle(color = ink, fontSize = with(density) { 10.dp.toSp() }, lineHeight = with(density) { 12.dp.toSp() }, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    val date = remember(today, style) {
        listOf(DateTimeFormatter.ofPattern("dd"), DateTimeFormatter.ofPattern("MMM")).map { measurer.measure(today.format(it).trimEnd('.').take(3).uppercase(), style) }
    }
    Canvas(Modifier.size(140.dp, 160.dp).graphicsLayer { alpha = show.value; rotationZ = -2f }) {
        scale(1.dp.toPx(), Offset.Zero) {
            for (i in 3 downTo 1) translate(0f, i * 1.2f) { drawPath(edge, shadow.copy(alpha = 0.05f)) }
            drawPath(edge, paper)
            drawRoundRect(field, Offset(12f, 12f), Size(116f, 136f), CornerRadius(3f))
            withTransform({ translate(30f, 40f); scale(80f / 24f, 80f / 24f, Offset.Zero) }) {
                motif.forEach { drawPath(it, accent, style = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            }
        }
        val u = 1.dp.toPx()
        val centre = Offset(34 * u, 40 * u)
        val size = 1.7f - 0.7f * mark.value
        if (mark.value > 0f) withTransform({ translate(78 * u, -26 * u); rotate(-12f, centre); scale(size, size, centre) }) {
            postmark(waves, ink.copy(alpha = ink.alpha * mark.value))
            date.forEachIndexed { i, t -> drawText(t, topLeft = Offset(34 * u - t.size.width / 2f, (28 + i * 12) * u), alpha = mark.value) }
        }
    }
}

/** Two rings and four waves, on a field of 120 x 80. */
private fun DrawScope.postmark(waves: Path, ink: androidx.compose.ui.graphics.Color) = scale(1.dp.toPx(), Offset.Zero) {
    drawCircle(ink, 25f, Offset(34f, 40f), style = Stroke(1.4f))
    drawCircle(ink, 20.5f, Offset(34f, 40f), style = Stroke(1.4f))
    drawPath(waves, ink, style = Stroke(1.4f))
}
