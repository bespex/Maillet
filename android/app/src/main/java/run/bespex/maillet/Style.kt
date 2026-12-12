package run.bespex.maillet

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
import androidx.compose.ui.unit.sp

// The app's own style, as in Tasqlet (A12): what people wrote (subjects, text) in a serif, what the app says in the
// system sans; the head's title light.

/** Font of what people wrote: subjects and mail text. */
val MailFont: FontFamily = FontFamily.Serif

/** The head of a view: "MAILLET" with a short accent stroke on the left; on the right a [title] and a line of [detail]. */
@Composable
fun Header(title: String, detail: String?) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 22.dp)) {
        Column {
            Text("MAILLET", fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp, color = mq.ink)
            Box(Modifier.padding(top = 8.dp).width(28.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(mq.accent))
        }
        Column(Modifier.weight(1f).padding(start = 16.dp), horizontalAlignment = Alignment.End) {
            Text(title, fontWeight = FontWeight.Light, fontSize = 26.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp, textAlign = TextAlign.End)
            if (detail != null) Text(detail, color = mq.muted, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.padding(top = 4.dp))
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
