package run.bespex.maillet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Search over all accounts and folders: the place is here, the search itself follows (UI concept, section 3). */
@Composable
fun SearchScreen() {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Header(stringResource(R.string.search), null)
        Text(stringResource(R.string.search_soon), color = mq.muted, fontSize = 17.sp, modifier = Modifier.padding(top = 24.dp))
    }
}
