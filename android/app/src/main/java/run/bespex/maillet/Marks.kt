package run.bespex.maillet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The shared look of the bespex apps (A42): the symbols of the shared concept, drawn from the
// same 24-unit paths as `../../../kit/docs/bedienkonzept/index.html`, and the logo that opens the search.

private val parsed = HashMap<String, Path>()

/** An SVG path on the 24-unit grid, parsed once. */
private fun path(d: String): Path = parsed.getOrPut(d) { PathParser().parsePathString(d).toPath() }

/** Draws the SVG path [d] (24-unit grid) as a fine line with round ends, or filled. */
private fun DrawScope.line(
    d: String, color: Color, width: Float, fill: Boolean = false,
    inner: androidx.compose.ui.graphics.drawscope.DrawTransform.() -> Unit = {},
) {
    val u = size.width / 24f
    withTransform({ scale(u, u, pivot = Offset.Zero); inner() }) {
        if (fill) drawPath(path(d), color, style = androidx.compose.ui.graphics.drawscope.Fill)
        drawPath(path(d), color, style = Stroke(width / u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A symbol: [ink] for the line, [mark] for the one part that "lives" (the accent when open). */
typealias Symbol = DrawScope.(ink: Color, mark: Color, width: Float) -> Unit

/** A symbol drawn from one path. */
fun pathMark(d: String): Symbol = { ink, _, w -> line(d, ink, w) }

/** "Im Blick": viewfinder corners, the dot is the focus. */
val NavInView: Symbol = { ink, mark, w ->
    line("M4 9V6a2 2 0 0 1 2-2h3M15 4h3a2 2 0 0 1 2 2v3M20 15v3a2 2 0 0 1-2 2h-3M9 20H6a2 2 0 0 1-2-2v-3", ink, w)
    line("M14.6 12a2.6 2.6 0 1 1-5.2 0 2.6 2.6 0 0 1 5.2 0z", mark, w, fill = true)
}

/** "Gemerkt": a star with a glowing core, the star of the mail. */
val NavKept: Symbol = { ink, mark, w ->
    line("M12 3.4l2.7 5.5 6 .9-4.4 4.2 1 6L12 17.2 6.7 20l1-6-4.4-4.2 6-.9z", ink, w)
    line("M12 3.4l2.7 5.5 6 .9-4.4 4.2 1 6L12 17.2 6.7 20l1-6-4.4-4.2 6-.9z", mark, 2.4f * (size.width / 24f), fill = true) {
        translate(12f, 12.9f); scale(.36f, .36f, Offset.Zero); translate(-12f, -12.6f)
    }
}

/** "Postfächer": a tray whose mouth is in the accent. */
val NavBoxes: Symbol = { ink, mark, w ->
    line("M3 13l3-8h12l3 8v6H3z", ink, w)
    line("M3 13h5l1 3h6l1-3h5", mark, w)
}

/** Folder and tile symbols. */
val InboxMark: Symbol = { ink, _, w -> line("M3 13l3-8h12l3 8v6H3zM3 13h5l1 3h6l1-3h5", ink, w) }
val SendMark: Symbol = { ink, _, w -> line("M4 12L20 4l-4 16-4-6zM12 14l8-10", ink, w) }
val DraftMark: Symbol = { ink, _, w -> line("M6 3h8l4 4v14H6zM14 3v4h4M9 13h6M9 17h4", ink, w) }
val ArchiveMark: Symbol = { ink, _, w -> line("M4 5h16v4H4zM6 9v10h12V9M10 13h4", ink, w) }
val TrashMark: Symbol = { ink, _, w -> line("M5 7h14M9 7V4h6v3M7 7l1 13h8l1-13", ink, w) }
val SpamMark: Symbol = { ink, _, w -> line("M20 12a8 8 0 1 1-16 0 8 8 0 0 1 16 0zM6.5 17.5l11-11", ink, w) }
val FolderMark: Symbol = { ink, _, w -> line("M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z", ink, w) }
val StarMark: Symbol = { ink, _, w -> line("M12 3.4l2.7 5.5 6 .9-4.4 4.2 1 6L12 17.2 6.7 20l1-6-4.4-4.2 6-.9z", ink, w) }
val ReplyMark: Symbol = { ink, _, w -> line("M10 7L5 12l5 5M5 12h8a6 6 0 0 1 6 6", ink, w) }
val WaitMark: Symbol = { ink, _, w -> line("M5 12h12M13 7l5 5-5 5", ink, w) }

/** "Ideen": a bulb whose filament lights up. */
val NavIdeas: Symbol = { ink, mark, w ->
    line("M9 18h6M10 21h4M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z", ink, w)
    line("M10 12.6l2-3.2 2 3.2", mark, w)
}

/** "Einstellungen": two sliders, one knob in the accent. */
val NavSettings: Symbol = { ink, mark, w ->
    line("M4 7h9M19 7h1M4 17h1M11 17h9", ink, w)
    line("M10.2 17a2.2 2.2 0 1 1-4.4 0 2.2 2.2 0 0 1 4.4 0z", ink, w)
    line("M18.2 7a2.2 2.2 0 1 1-4.4 0 2.2 2.2 0 0 1 4.4 0z", mark, w)
}

/** "In den Fokus nehmen": a ring with a dot. */
val FocusMark: Symbol = { ink, _, w ->
    line("M20 12a8 8 0 1 1-16 0 8 8 0 0 1 16 0z", ink, w)
    line("M14.6 12a2.6 2.6 0 1 1-5.2 0 2.6 2.6 0 0 1 5.2 0z", ink, w, fill = true)
}

/** "Danach": a list. */
val ListMark: Symbol = { ink, _, w -> line("M5 7h14M5 12h14M5 17h9", ink, w) }

/** "Zu Ideen" and "Idee": the bulb. */
val BulbMark: Symbol = { ink, _, w ->
    line("M9 18h6M10 21h4M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z", ink, w)
}

/** "Erledigt": a tick. */
val TickMark: Symbol = { ink, _, w -> line("M5 12.5l4.5 4.5L19 7", ink, w) }

/** "Bearbeiten": a pencil. */
val EditMark: Symbol = { ink, _, w -> line("M4 20l1-4L16 5l3 3L8 19zM14 7l3 3", ink, w) }

/** A drawn [symbol] of [size]; one colour unless [mark] differs. */
@Composable
fun SymbolIcon(symbol: Symbol, ink: Color, modifier: Modifier = Modifier, mark: Color = ink, size: androidx.compose.ui.unit.Dp = 24.dp, stroke: Float = 1.7f) {
    val u = with(LocalDensity.current) { size.toPx() / 24f }
    Canvas(modifier.then(Modifier.width(size).height(size))) { symbol(ink, mark, stroke * u) }
}

/**
 * The logo of the app: the name, the stroke under "MAIL" and before the name the sign of what a tap does, in the accent
 * colour: the magnifier opens the search, with [back] an angle leads back. The name stands at the same place either way,
 * so the head does not move between views. The name is a path, not text, so it looks the same on every phone
 * (`kit/docs/bedienkonzept/logo/maillet.svg`, made by `kit/tools/logo-paths.py`). It is at least [LOGO_BOX] high, with a
 * springy tap and a description for screen readers. [name] is only the word the description is about.
 */
@Composable
fun Logo(name: String, description: String, modifier: Modifier = Modifier, back: Boolean = false, onClick: () -> Unit) {
    val ink = mq.ink
    val accent = mq.accent
    val press = remember { MutableInteractionSource() }
    val tick = rememberTick()
    val word = remember { PathParser().parsePathString(LOGO_NAME).toPath() }
    Box(
        modifier.heightIn(min = LOGO_BOX).springy(press)
            .clickable(interactionSource = press, indication = null, role = Role.Button) { tick(); onClick() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.width((LOGO_W / LOGO_H * LOGO_HEIGHT.value).dp).height(LOGO_HEIGHT)) {
            val s = size.height / LOGO_H
            val w = 6.5f * s
            fun p(x: Float, y: Float) = Offset(x * s, y * s)
            withTransform({ scale(s, s, pivot = Offset.Zero); translate(LOGO_DX, 0f) }) { drawPath(word, ink, style = androidx.compose.ui.graphics.drawscope.Fill) }
            drawLine(accent, p(84.7f, 80f), p(233.2f, 80f), w, StrokeCap.Round)
            if (back) {
                // The angle fills the space of the magnifier: from the height of the capitals down to the stroke.
                val angle = Path().apply { moveTo(62f * s, 22f * s); lineTo(33f * s, 51f * s); lineTo(62f * s, 80f * s) }
                drawPath(angle, accent, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            } else {
                drawCircle(accent, 23f * s, p(34f, 45f), style = Stroke(w))
                drawLine(accent, p(50.3f, 61.3f), p(66f, 77f), w, StrokeCap.Round)
            }
        }
    }
}

/**
 * The logo for a narrow place (A64): the sign alone, magnifier or angle, in the accent; with [name] the word small below it and
 * the stroke under "MAIL", as at the top of the rail. 48 dp wide at least, springy, with a description for screen readers.
 */
@Composable
fun LogoMark(description: String, modifier: Modifier = Modifier, back: Boolean = false, name: Boolean = false, onClick: () -> Unit) {
    val ink = mq.ink
    val accent = mq.accent
    val press = remember { MutableInteractionSource() }
    val tick = rememberTick()
    val word = remember { PathParser().parsePathString(LOGO_NAME).toPath() }
    Box(
        modifier.heightIn(min = LOGO_BOX).width(if (name) 72.dp else LOGO_BOX).springy(press)
            .clickable(interactionSource = press, indication = null, role = Role.Button) { tick(); onClick() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.width(if (name) 64.dp else 28.dp).height(if (name) 44.dp else 28.dp)) {
            // The sign spans x 11…66 and y 22…80 of the drawing; it is scaled to [sign] and centred at the top.
            val sign = if (name) 26.dp.toPx() else size.height
            val s = sign / 58f
            val ox = size.width / 2 - 38.5f * s
            val oy = -22f * s
            val w = 6.5f * s
            fun p(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)
            if (back) {
                val angle = Path().apply { moveTo(p(62f, 22f).x, p(62f, 22f).y); lineTo(p(33f, 51f).x, p(33f, 51f).y); lineTo(p(62f, 80f).x, p(62f, 80f).y) }
                drawPath(angle, accent, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
            } else {
                drawCircle(accent, 23f * s, p(34f, 45f), style = Stroke(w))
                drawLine(accent, p(50.3f, 61.3f), p(66f, 77f), w, StrokeCap.Round)
            }
            if (name) {
                // The word spans x 13…288 and y 24…64 of the drawing (before it is moved right for the sign).
                val n = size.width / 280f
                val nx = (size.width - 275f * n) / 2 - 13f * n
                val ny = size.height - 83f * n
                withTransform({ translate(nx, ny); scale(n, n, pivot = Offset.Zero) }) { drawPath(word, ink, style = androidx.compose.ui.graphics.drawscope.Fill) }
                drawLine(accent, Offset(nx + 16.7f * n, ny + 80f * n), Offset(nx + 165.2f * n, ny + 80f * n), 6.5f * n, StrokeCap.Round)
            }
        }
    }
}

/** The drawing is [LOGO_W] by [LOGO_H] units; the name is moved right by [LOGO_DX] to leave room for the sign. */
private const val LOGO_W = 372f
private const val LOGO_H = 112f
private const val LOGO_DX = 68f
/** Height of the drawing and of its tap area; the logo is centred in the area. */
val LOGO_HEIGHT = 40.dp
val LOGO_BOX = 48.dp
/** Distance from the top of the tap area to the line the name stands on: titles beside the logo stand on it too. */
val LOGO_BASELINE = (LOGO_BOX - LOGO_HEIGHT) / 2 + LOGO_HEIGHT * (64f / LOGO_H)

/** The name of the logo as a path in the units of the drawing (from the kit's SVG). */
private const val LOGO_NAME = "M31.07 64 17.91 28.94H17.69Q17.86 30.68 17.97 33.62Q18.08 36.56 18.08 39.75V64H13.43V24.02H20.88L33.2 56.78H33.42L45.97 24.02H53.36V64H48.38V39.42Q48.38 36.5 48.52 33.65Q48.66 30.79 48.77 29H48.54L35.22 64ZM98.31 64 93.5 51.62H77.65L72.89 64H67.79L83.42 23.85H87.95L103.52 64ZM87.5 35.05Q87.34 34.6 86.94 33.42Q86.55 32.25 86.19 30.99Q85.82 29.73 85.6 29.06Q85.21 30.79 84.7 32.44Q84.2 34.1 83.86 35.05L79.33 47.14H91.98ZM129.26 64H114.82V61.09L119.52 60.02V28.05L114.82 26.93V24.02H129.26V26.93L124.56 28.05V60.02L129.26 61.09ZM145.99 64V24.02H151.03V59.52H168.5V64ZM184.34 64V24.02H189.38V59.52H206.85V64ZM245.02 64H222.68V24.02H245.02V28.44H227.72V40.93H244.02V45.3H227.72V59.58H245.02ZM275.47 64H270.43V28.44H257.94V24.02H287.9V28.44H275.47Z"
