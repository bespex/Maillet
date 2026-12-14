package run.bespex.maillet

import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp

// The app's own style, as in Tasqlet (A12): what people wrote (subjects, text) in a serif, what the app says in the
// system sans; the head's title light.

/** Font of what people wrote: subjects and mail text. */
val MailFont: FontFamily = FontFamily.Serif

/** Opens the search from the logo; provided by the app, so every head can carry the logo (A30). */
val LocalOpenSearch = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

/**
 * The head of a view: the logo on the left, which is the search field; on the right a [title] and a line of [detail].
 * With [onBack] (a sub view) an arrow in the accent colour stands before the logo, and a tap on arrow or logo goes back
 * instead of opening the search.
 */
@Composable
fun Header(title: String, detail: String?, onBack: (() -> Unit)? = null, extra: (@Composable () -> Unit)? = null) {
    val search = LocalOpenSearch.current
    val back = androidx.compose.ui.res.stringResource(R.string.back)
    Row(Modifier.fillMaxWidth().padding(end = 4.dp, bottom = 18.dp)) {
        if (onBack != null) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(width = 36.dp, height = 48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onBack)
                    .semantics { contentDescription = back },
                contentAlignment = Alignment.CenterStart,
            ) { Ic("back", mq.accent, 28.dp) }
            Logo("MAILLET", back, onClick = onBack)
        } else Logo("MAILLET", androidx.compose.ui.res.stringResource(R.string.search_open), onClick = search)
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 4.dp), horizontalAlignment = Alignment.End) {
            Text(title, fontWeight = FontWeight.Light, fontSize = 26.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp, textAlign = TextAlign.End)
            if (extra != null) Box(Modifier.padding(top = 4.dp)) { extra() }
            else if (detail != null) Text(detail, color = mq.muted, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** A section head: small, spaced capitals, the count on the right. */
@Composable
fun Label(text: String, count: Int? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 30.dp, bottom = 12.dp)) {
        Text(text.uppercase(), color = mq.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
        if (count != null) Text(count.toString(), color = mq.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A number that rolls when it changes: down counts upwards out of sight, up the other way (M6). */
@Composable
fun Rolling(value: Int, content: @Composable (Int) -> Unit) {
    androidx.compose.animation.AnimatedContent(
        value,
        transitionSpec = {
            val down = targetState < initialState
            (androidx.compose.animation.slideInVertically(tween(220)) { if (down) -it else it } + androidx.compose.animation.fadeIn(tween(220))) togetherWith
                (androidx.compose.animation.slideOutVertically(tween(220)) { if (down) it else -it } + androidx.compose.animation.fadeOut(tween(160)))
        },
        label = "roll",
    ) { content(it) }
}
