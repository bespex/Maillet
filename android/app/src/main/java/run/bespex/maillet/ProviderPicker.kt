package run.bespex.maillet

import run.bespex.maillet.kit.formWidth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** First step of "Add account": choose a known service, or "Other" for servers entered by hand. */
@Composable
fun ProviderPicker(providers: List<MailProvider>, onBack: () -> Unit, onPick: (MailProvider?) -> Unit, pendingShare: Boolean = false) {
    BackHandler(onBack = onBack)
    SubFrame(stringResource(R.string.add_account), onBack) {
    Column(Modifier.formWidth().fillMaxSize().background(mq.page).statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 40.dp)) {
        Header(stringResource(R.string.add_account), null, onBack, below = {
            HeadHint(stringResource(if (pendingShare) R.string.setup_pending_share else R.string.pick_hint))
        })
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            providers.sortedBy { it.name.lowercase() }.forEach { p ->
                Row(
                    Modifier.fillMaxWidth().card(RoundedCornerShape(20.dp), lift = 4.dp).clickable(role = Role.Button) { onPick(p) }.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.name, color = mq.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
            }
            Row(
                Modifier.fillMaxWidth().card(RoundedCornerShape(20.dp), lift = 4.dp).clickable(role = Role.Button) { onPick(null) }.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.pick_other), color = mq.accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
        }
    }
    }
}
