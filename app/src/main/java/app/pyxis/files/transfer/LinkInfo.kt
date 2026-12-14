package app.pyxis.files.transfer

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import java.io.File

/**
 * The physical link the phone uses right now: Wi-Fi standard, band and link rate, or Ethernet
 * with its line speed. Shown next to transfers, so a slow SMB copy can be traced back to the
 * network (e.g. a 2.4 GHz Wi-Fi 4 link at 72 Mbit/s caps out around 5 MB/s).
 */
sealed interface LinkInfo {
    /** True if the link is routed through a VPN (e.g. Tailscale or WireGuard). */
    val viaVpn: Boolean

    data class Wifi(
        /** 4, 5, 6, 7 or null if unknown (Android < 11 or legacy 802.11a/b/g). */
        val generation: Int?,
        /** IEEE name, e.g. "802.11ax". */
        val ieee: String?,
        /** Wi-Fi 6E: Wi-Fi 6 on the 6 GHz band. */
        val sixE: Boolean,
        val bandGhz: String?,
        /** Receive / transmit link rate in Mbit/s; -1 if unknown. */
        val rxMbps: Int,
        val txMbps: Int,
        val rssi: Int?,
        override val viaVpn: Boolean,
    ) : LinkInfo {
        /** Signal quality 0..4 from RSSI, like the status bar. */
        val signalLevel: Int?
            get() = rssi?.let {
                when {
                    it >= -55 -> 4
                    it >= -65 -> 3
                    it >= -75 -> 2
                    it >= -85 -> 1
                    else -> 0
                }
            }
    }

    data class Ethernet(
        /** Line speed in Mbit/s (10, 100, 1000, 2500, ...) or null if Android doesn't reveal it. */
        val mbps: Int?,
        override val viaVpn: Boolean,
    ) : LinkInfo

    data class Cellular(override val viaVpn: Boolean) : LinkInfo

    data object None : LinkInfo {
        override val viaVpn = false
    }

    companion object {
        fun read(context: Context): LinkInfo = runCatching { readUnsafe(context) }.getOrDefault(None)

        private fun readUnsafe(context: Context): LinkInfo {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return None
            val active = cm.activeNetwork ?: return None
            val caps = cm.getNetworkCapabilities(active) ?: return None
            val vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            // Through a VPN the active network is the tunnel: describe the physical network below it.
            val (network, physical) = if (vpn) underlying(cm) ?: return None else active to caps
            return when {
                physical.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Ethernet(ethernetMbps(cm, network), vpn)
                physical.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> wifi(context, physical, vpn)
                physical.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Cellular(vpn)
                else -> None
            }
        }

        @Suppress("DEPRECATION")
        private fun underlying(cm: ConnectivityManager): Pair<Network, NetworkCapabilities>? {
            val all = cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let { n to it } }
                .filter { !it.second.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }
            return all.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) }
                ?: all.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
                ?: all.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) }
        }

        private fun wifi(context: Context, caps: NetworkCapabilities, vpn: Boolean): LinkInfo {
            // Link rate, standard and band are not location data, so the WifiInfo from the
            // network capabilities carries them without the location permission.
            val fromCaps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) caps.transportInfo as? WifiInfo else null
            @Suppress("DEPRECATION")
            val info = fromCaps ?: (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.connectionInfo
                ?: return Wifi(null, null, false, null, -1, -1, null, vpn)
            val freq = info.frequency
            val band = when (freq) {
                in 2400..2500 -> "2.4"
                in 4900..5900 -> "5"
                in 5925..7125 -> "6"
                in 58000..71000 -> "60"
                else -> null
            }
            var generation: Int? = null
            var ieee: String? = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                when (info.wifiStandard) {
                    ScanResult.WIFI_STANDARD_11N -> { generation = 4; ieee = "802.11n" }
                    ScanResult.WIFI_STANDARD_11AC -> { generation = 5; ieee = "802.11ac" }
                    ScanResult.WIFI_STANDARD_11AX -> { generation = 6; ieee = "802.11ax" }
                    ScanResult.WIFI_STANDARD_11AD -> { ieee = "802.11ad" }
                    WIFI_STANDARD_11BE -> { generation = 7; ieee = "802.11be" }
                    ScanResult.WIFI_STANDARD_LEGACY -> { ieee = if (band == "5") "802.11a" else "802.11b/g" }
                }
            }
            val (rx, tx) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                info.rxLinkSpeedMbps to info.txLinkSpeedMbps
            } else info.linkSpeed to info.linkSpeed
            val link = info.linkSpeed
            val rssi = info.rssi.takeIf { it in -126..-1 }
            return Wifi(
                generation = generation, ieee = ieee, sixE = generation == 6 && band == "6", bandGhz = band,
                rxMbps = if (rx > 0) rx else link, txMbps = if (tx > 0) tx else link, rssi = rssi, viaVpn = vpn,
            )
        }

        /** ScanResult.WIFI_STANDARD_11BE (API 33); the value is stable, so older SDKs report it too. */
        private const val WIFI_STANDARD_11BE = 8

        /**
         * Android has no public API for the Ethernet line speed; the kernel reports it in sysfs,
         * which many devices (TV boxes, tablets with USB adapters) let apps read.
         */
        private fun ethernetMbps(cm: ConnectivityManager, network: Network): Int? {
            val iface = cm.getLinkProperties(network)?.interfaceName ?: return null
            return runCatching { File("/sys/class/net/$iface/speed").readText().trim().toInt() }.getOrNull()?.takeIf { it > 0 }
        }
    }
}
