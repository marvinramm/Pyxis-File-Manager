package app.pyxis.files.ui.transfers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.pyxis.files.R
import app.pyxis.files.core.Format
import app.pyxis.files.transfer.LinkInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.text.DecimalFormat

/** Wi-Fi standard and link rate (or Ethernet speed) of the current network, refreshed live. */
@Composable
fun LinkCard(preview: LinkInfo? = null) {
    val context = LocalContext.current
    var link by remember { mutableStateOf(preview) }
    if (preview == null) LaunchedEffect(Unit) {
        while (isActive) {
            link = withContext(Dispatchers.IO) { LinkInfo.read(context.applicationContext) }
            delay(2000)
        }
    }
    val l = link ?: return
    val icon = when (l) {
        is LinkInfo.Wifi -> Icons.Rounded.Wifi
        is LinkInfo.Ethernet -> Icons.Rounded.Cable
        is LinkInfo.Cellular -> Icons.Rounded.SignalCellularAlt
        LinkInfo.None -> Icons.Rounded.WifiOff
    }
    val title: String
    val lines = mutableListOf<String>()
    var tip: String? = null
    when (l) {
        is LinkInfo.Wifi -> {
            val name = when {
                l.sixE -> "Wi-Fi 6E"
                l.generation != null -> "Wi-Fi ${l.generation}"
                else -> "Wi-Fi"
            }
            val detail = listOfNotNull(l.ieee, l.bandGhz?.let { "$it GHz" })
            title = if (detail.isEmpty()) name else name + " (" + detail.joinToString(" · ") + ")"
            if (l.rxMbps > 0 || l.txMbps > 0) {
                lines += stringResource(R.string.link_rates, mbps(l.rxMbps), mbps(l.txMbps))
                // SMB over Wi-Fi typically reaches 50–65 % of the PHY rate.
                if (l.rxMbps > 0) lines += stringResource(R.string.link_realistic, Format.speed(l.rxMbps * 1e6 / 8 * 0.6))
            }
            l.signalLevel?.let { level ->
                val name = stringResource(
                    when (level) {
                        4 -> R.string.signal_excellent
                        3 -> R.string.signal_good
                        2 -> R.string.signal_fair
                        1 -> R.string.signal_weak
                        else -> R.string.signal_poor
                    }
                )
                lines += stringResource(R.string.link_signal, name, l.rssi ?: 0)
            }
            tip = when {
                l.bandGhz == "2.4" -> stringResource(R.string.link_tip_24ghz)
                (l.signalLevel ?: 4) <= 1 -> stringResource(R.string.link_tip_signal)
                else -> null
            }
        }
        is LinkInfo.Ethernet -> {
            val m = l.mbps
            title = when {
                m == null -> "Ethernet"
                m >= 1000 -> DecimalFormat("0.#").format(m / 1000.0).let { if (it == "1") "Gigabit Ethernet" else "$it Gigabit Ethernet" }
                m == 100 -> "Fast Ethernet"
                else -> "Ethernet"
            }
            lines += l.mbps?.let { stringResource(R.string.link_ethernet_speed, mbps(it), Format.speed(it * 1e6 / 8 * 0.94)) }
                ?: stringResource(R.string.link_speed_unknown)
            if (l.mbps != null && l.mbps <= 100) tip = stringResource(R.string.link_tip_100mbit)
        }
        is LinkInfo.Cellular -> title = stringResource(R.string.link_cellular)
        LinkInfo.None -> title = stringResource(R.string.link_none)
    }
    if (l.viaVpn) lines += stringResource(R.string.link_vpn)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shape = MaterialTheme.shapes.large,
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(40.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onTertiaryContainer) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.link_title), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleSmall)
                lines.forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                tip?.let {
                    Spacer(Modifier.size(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
        }
    }
}

private fun mbps(value: Int): String = if (value > 0) "$value Mbit/s" else "–"
