package run.bespex.maillet

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The icons of the desktop and the click dummy, as stroked paths on a 24 x 24 grid.
private val PATHS: Map<String, List<String>> = mapOf(
    "check" to listOf("M5 12l5 5L20 7"),
    "task" to listOf("M7 3h10a4 4 0 0 1 4 4v10a4 4 0 0 1-4 4H7a4 4 0 0 1-4-4V7a4 4 0 0 1 4-4z", "M8 12l3 3 5-6"),
    "folder" to listOf("M3 6a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"),
    "trash" to listOf("M3 6h18", "M8 6V4h8v2", "M6 6l1 14h10l1-14"),
    // The star of the bottom bar ("Gemerkt"); "starfill" is the one of a kept mail.
    "star" to listOf("M12 3.4l2.7 5.5 6 .9-4.4 4.2 1 6L12 17.2 6.7 20l1-6-4.4-4.2 6-.9z"),
    "starfill" to listOf("M12 3.4l2.7 5.5 6 .9-4.4 4.2 1 6L12 17.2 6.7 20l1-6-4.4-4.2 6-.9z"),
    "eye" to listOf("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0"),
    "eyeoff" to listOf("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0", "M4 4l16 16"),
    "mute" to listOf("M11 5L6 9H2v6h4l5 4z", "M22 9l-6 6M16 9l6 6"),
    "more" to listOf("M4 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0", "M18 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0"),
    "reply" to listOf("M9 14L4 9l5-5", "M4 9h10a6 6 0 0 1 6 6v3"),
    "replyall" to listOf("M8 14L3 9l5-5", "M13 14L8 9l5-5", "M8 9h7a6 6 0 0 1 6 6v3"),
    "fwd" to listOf("M15 14l5-5-5-5", "M20 9H10a6 6 0 0 0-6 6v3"),
    "back" to listOf("M15 18l-6-6 6-6"),
    "x" to listOf("M6 6l12 12M18 6L6 18"),
    "search" to listOf("M4 11a7 7 0 1 0 14 0a7 7 0 1 0-14 0", "M20 20l-4-4"),
    "gear" to listOf("M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0", "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"),
    "edit" to listOf("M4 20h4L19 9l-4-4L4 16z", "M13 7l4 4"),
    "send" to listOf("M22 2L11 13", "M22 2l-7 20-4-9-9-4z"),
    "clock" to listOf("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M12 7v5l3 2"),
    "inbox" to listOf("M3 13h5l1.5 3h5L16 13h5", "M5 5h14l2 8v6H3v-6z"),
    "box" to listOf("M3 3h18a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M4 8v12h16V8M10 12h4"),
    "file" to listOf("M6 2h8l5 5v15H6z", "M14 2v5h5"),
    "save" to listOf("M12 3v12", "M7 10l5 5 5-5", "M5 21h14"),
    "share" to listOf("M12 15V3", "M7 8l5-5 5 5", "M5 12v8h14v-8"),
    "clip" to listOf("M21 11l-8.5 8.5a5 5 0 0 1-7-7L14 4a3.5 3.5 0 0 1 5 5l-8.5 8.5a2 2 0 0 1-3-3L15 7"),
    "image" to listOf("M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", "M7 10a2 2 0 1 0 4 0a2 2 0 1 0-4 0", "M21 17l-5-5-8 8"),
    "user" to listOf("M8 8a4 4 0 1 0 8 0a4 4 0 1 0-8 0", "M4 21a8 8 0 0 1 16 0"),
    "userplus" to listOf("M6 8a4 4 0 1 0 8 0a4 4 0 1 0-8 0", "M2 21a8 8 0 0 1 14-5M19 14v6M16 17h6"),
    "focus" to listOf("M4 12a8 8 0 1 0 16 0a8 8 0 1 0-16 0", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0-2 0"),
    "copy" to listOf("M9 9h11v11H9z", "M5 15H4V4h11v1"),
    "cal" to listOf("M4 5h16v15H4z", "M4 10h16M8 3v4M16 3v4"),
    "web" to listOf("M14 4h6v6", "M20 4l-9 9", "M18 14v6H4V6h6"),
    "ban" to listOf("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M5.6 5.6l12.8 12.8"),
    "chev" to listOf("M6 9l6 6 6-6"),
    "refresh" to listOf("M20 11a8 8 0 0 0-14.6-4.5L4 8", "M4 3v5h5", "M4 13a8 8 0 0 0 14.6 4.5L20 16", "M20 21v-5h-5"),
    "download" to listOf("M12 3v12", "M7 10l5 5 5-5", "M4 21h16"),
    "info" to listOf("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M12 16v-4", "M12 8h.01"),
)

private val cache = HashMap<String, ImageVector>()

private fun vector(name: String): ImageVector = cache.getOrPut(name) {
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (d in PATHS.getValue(name)) {
            addPath(
                pathData = addPathNodes(d), fill = if (name == "starfill") SolidColor(Color.Black) else null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}

/** An icon by name, drawn in [tint]. */
@Composable
fun Ic(name: String, tint: Color = mq.ink, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val v = remember(name) { vector(name) }
    androidx.compose.material3.Icon(v, contentDescription = null, tint = tint, modifier = modifier.size(size))
}
