package app.pyxis.files.smb

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

/** Wakes a sleeping PC or NAS with a "magic packet". Works inside the local network only. */
object WakeOnLan {
    private val hex = Regex("[0-9a-fA-F]{12}")

    /** Accepts AA:BB:CC:DD:EE:FF, AA-BB-..., AABB.CCDD.EEFF and AABBCCDDEEFF. */
    fun parseMac(text: String): ByteArray? {
        val digits = text.filter { it !in ":-. " }
        if (!hex.matches(digits)) return null
        return ByteArray(6) { digits.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    fun format(mac: ByteArray): String = mac.joinToString(":") { "%02X".format(it) }

    /** Six times FF, then the MAC address sixteen times. */
    fun packet(mac: ByteArray): ByteArray = ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { mac[it % 6] }

    suspend fun wake(context: Context, mac: ByteArray) = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val targets = buildList {
            add(InetAddress.getByName("255.255.255.255"))
            cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.forEach { la ->
                (la.address as? Inet4Address)?.let { broadcast(it, la.prefixLength) }?.let(::add)
            }
        }.distinct()
        val data = packet(mac)
        var sent = 0
        var error: Exception? = null
        DatagramSocket().use { socket ->
            socket.broadcast = true
            repeat(3) {
                for (target in targets) for (port in intArrayOf(9, 7)) {
                    try {
                        socket.send(DatagramPacket(data, data.size, target, port))
                        sent++
                    } catch (e: Exception) {
                        error = e
                    }
                }
            }
        }
        if (sent == 0) throw error ?: java.io.IOException("No network")
    }

    internal fun broadcast(address: Inet4Address, prefix: Int): InetAddress? {
        if (prefix !in 1..30) return null
        val ip = address.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
        val b = ip or (0xFFFFFFFFL shr prefix)
        return InetAddress.getByAddress(byteArrayOf((b shr 24).toByte(), (b shr 16).toByte(), (b shr 8).toByte(), b.toByte()))
    }
}
