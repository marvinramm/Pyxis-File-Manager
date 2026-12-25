package app.pyxis.files.smb

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** Finds SMB servers in the local network: a parallel port-445 sweep plus NetBIOS names. */
object NetworkScanner {
    data class Host(val address: String, val name: String?)

    fun localSubnet(context: Context): Pair<Inet4Address, Int>? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
        val la = lp.linkAddresses.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress } ?: return null
        return la.address as Inet4Address to la.prefixLength
    }

    suspend fun scan(context: Context, onFound: (Host) -> Unit): List<Host> = withContext(Dispatchers.IO) {
        val (addr, prefix) = localSubnet(context) ?: return@withContext emptyList()
        val ip = addr.address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
        // Limit the sweep to at most a /24 around our own address.
        val bits = (32 - prefix).coerceIn(1, 8)
        val mask = (0xFFFFFFFFL shl bits) and 0xFFFFFFFFL
        val network = ip and mask
        val count = (1L shl bits) - 2
        val gate = Semaphore(64)
        coroutineScope {
            (1..count).map { i ->
                async {
                    gate.withPermit {
                        val host = network + i
                        if (host == ip) return@withPermit null
                        val a = InetAddress.getByAddress(
                            byteArrayOf((host shr 24).toByte(), (host shr 16).toByte(), (host shr 8).toByte(), host.toByte())
                        )
                        if (isOpen(a, 445)) Host(a.hostAddress!!, netbiosName(a)).also(onFound) else null
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun isOpen(a: InetAddress, port: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(a, port), 350); true }
    }.getOrDefault(false)

    fun netbiosName(a: InetAddress): String? = nodeStatus(a)?.first

    /** The MAC address a server reports about itself. Windows does; Samba usually answers with zeros. */
    fun macAddress(a: InetAddress): ByteArray? = nodeStatus(a)?.second?.takeIf { mac -> mac.any { it != 0.toByte() } }

    /** NetBIOS node status query (UDP 137) - returns the computer name, e.g. "NAS", and the MAC address. */
    private fun nodeStatus(a: InetAddress): Pair<String?, ByteArray?>? = runCatching {
        DatagramSocket().use { sock ->
            sock.soTimeout = 500
            val q = ByteArray(50)
            q[0] = 0x13; q[1] = 0x37 // transaction id
            q[5] = 1 // one question
            q[12] = 0x20
            // "*" followed by 15 NUL bytes, first-level encoded
            val name = ByteArray(16).also { it[0] = '*'.code.toByte() }
            for (i in 0 until 16) {
                val b = name[i].toInt() and 0xFF
                q[13 + i * 2] = ('A'.code + (b shr 4)).toByte()
                q[14 + i * 2] = ('A'.code + (b and 0x0F)).toByte()
            }
            q[45] = 0
            q[47] = 0x21 // NBSTAT
            q[49] = 0x01 // IN
            sock.send(DatagramPacket(q, q.size, a, 137))
            val buf = ByteArray(1024)
            val p = DatagramPacket(buf, buf.size)
            sock.receive(p)
            val n = buf[56].toInt() and 0xFF
            val macAt = 57 + n * 18
            val mac = if (macAt + 6 <= p.length) buf.copyOfRange(macAt, macAt + 6) else null
            for (i in 0 until n) {
                val off = 57 + i * 18
                if (off + 18 > p.length) break
                val suffix = buf[off + 15].toInt() and 0xFF
                val group = buf[off + 16].toInt() and 0x80 != 0
                if (!group && (suffix == 0x00 || suffix == 0x20)) {
                    return@use String(buf, off, 15, Charsets.US_ASCII).trim() to mac
                }
            }
            null to mac
        }
    }.getOrNull()
}
