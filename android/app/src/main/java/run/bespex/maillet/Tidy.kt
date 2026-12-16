package run.bespex.maillet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * The question about an old inbox (A32), asked once per account: move what is old to the archive, leave it lying and hide it
 * behind a fixed cutoff, or show everything. Moving goes in chunks with progress; it can be stopped, and what is moved stays moved.
 */
@Composable
fun TidyDialog(model: MailModel) {
    val state by model.tidy.collectAsState()
    val t = state ?: return
    Dialog(
        onDismissRequest = { if (!t.busy) model.tidyLater() },
        properties = DialogProperties(dismissOnBackPress = !t.busy, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(28.dp)).background(mq.page).padding(22.dp)) {
            Text(stringResource(R.string.tidy_title, t.account.label, t.total), fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp)
            Text(stringResource(R.string.tidy_older, t.old, t.days), color = mq.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
            if (t.busy) {
                Text(stringResource(R.string.tidy_busy, t.moved, t.old), fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                LinearProgressIndicator(
                    progress = { if (t.old > 0) t.moved.toFloat() / t.old else 0f }, color = mq.accent, trackColor = mq.surface3,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 10.dp),
                )
                Text(stringResource(R.string.tidy_busy_hint), color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 16.dp))
                SecondaryButton(stringResource(R.string.tidy_stop), model::tidyStop)
            } else {
                PrimaryButton(stringResource(R.string.tidy_archive), model::tidyArchive)
                Note(R.string.tidy_archive_note)
                SecondaryButton(stringResource(R.string.tidy_hide), { model.tidyChoose(true) })
                Note(R.string.tidy_hide_note)
                SecondaryButton(stringResource(R.string.tidy_all), { model.tidyChoose(false) })
                Note(R.string.tidy_all_note)
                Text(
                    stringResource(R.string.tidy_later), color = mq.accent, fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { model.tidyLater() }.padding(14.dp),
                )
            }
        }
    }
}

@Composable
private fun Note(text: Int) {
    Text(stringResource(text), color = mq.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp, start = 4.dp, end = 4.dp))
}
