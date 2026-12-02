package app.pyxis.files.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.pyxis.files.Graph
import app.pyxis.files.R
import app.pyxis.files.ui.LocalNavigator
import app.pyxis.files.ui.Screen
import kotlinx.coroutines.delay

/** Toolbar button to the transfer list; shows a live badge and ring while jobs run. */
@Composable
fun TransfersButton() {
    val nav = LocalNavigator.current
    val jobs by Graph.transfers.jobs.collectAsState()
    if (jobs.isEmpty()) return
    var active by remember { mutableIntStateOf(Graph.transfers.activeCount) }
    LaunchedEffect(jobs) {
        while (true) {
            active = Graph.transfers.activeCount
            delay(500)
        }
    }
    IconButton(onClick = { nav.push(Screen.Transfers) }) {
        BadgedBox(badge = { if (active > 0) Badge { androidx.compose.material3.Text(active.toString()) } }) {
            Icon(Icons.Rounded.SwapVert, stringResource(R.string.transfers))
        }
        if (active > 0) CircularProgressIndicator(Modifier.size(40.dp), strokeWidth = 2.dp)
    }
}
