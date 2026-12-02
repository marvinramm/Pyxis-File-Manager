package app.pyxis.files.smb

import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/**
 * Keeps one authenticated SMB session per server and reuses tree connections (shares), so browsing
 * and transfers never pay the connection + authentication round-trips twice.
 */
class SmbPool(private val lookup: (String) -> SmbServer?) {

    private fun config(encrypt: Boolean): SmbConfig = SmbConfig.builder()
        .withDialects(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0, SMB2Dialect.SMB_2_1, SMB2Dialect.SMB_2_0_2)
        // Large I/O: smbj uses min(this, server maximum) - typically 1-8 MiB with multi-credit.
        .withBufferSize(8 shl 20)
        .withSocketFactory(TunedSocketFactory)
        .withSoTimeout(60, TimeUnit.SECONDS)
        .withTimeout(60, TimeUnit.SECONDS)
        .withSigningRequired(false)
        .withEncryptData(encrypt)
        .withDfsEnabled(false)
        .withMultiProtocolNegotiate(true)
        .build()

    private val plainClient by lazy { SMBClient(config(false)) }
    private val encryptedClient by lazy { SMBClient(config(true)) }

    private class Entry(val fingerprint: String, val connection: Connection, val session: Session) {
        val shares = ConcurrentHashMap<String, DiskShare>()
    }

    private val entries = ConcurrentHashMap<String, Entry>()
    private val locks = ConcurrentHashMap<String, Any>()
    private val shareCache = ConcurrentHashMap<String, List<ShareEnum.ShareInfo>>()

    fun server(id: String): SmbServer =
        lookup(id) ?: throw IllegalStateException("Server not found")

    private fun fingerprint(s: SmbServer) = listOf(s.host, s.port, s.username, s.password, s.domain, s.guest, s.encrypt).joinToString("\u0000")

    /** Returns a live session for the server, reconnecting when needed. Blocking. */
    fun session(server: SmbServer): Session = synchronized(locks.getOrPut(server.id) { Any() }) {
        val current = entries[server.id]
        if (current != null && current.fingerprint == fingerprint(server) && current.connection.isConnected) {
            return current.session
        }
        current?.let { close(it) }
        val client = if (server.encrypt) encryptedClient else plainClient
        val connection = client.connect(server.host.trim(), server.port)
        val auth = when {
            server.guest -> AuthenticationContext.guest()
            server.username.isBlank() -> AuthenticationContext.anonymous()
            else -> AuthenticationContext(server.username.trim(), server.password.toCharArray(), server.domain.trim().ifBlank { null })
        }
        val session = try {
            connection.authenticate(auth)
        } catch (e: Exception) {
            runCatching { connection.close() }
            throw e
        }
        entries[server.id] = Entry(fingerprint(server), connection, session)
        session
    }

    fun share(server: SmbServer, name: String): DiskShare {
        val session = session(server)
        val entry = entries[server.id]!!
        entry.shares[name.lowercase()]?.let { if (it.isConnected) return it }
        val share = session.connectShare(name) as? DiskShare
            ?: throw IllegalStateException("$name is not a disk share")
        entry.shares[name.lowercase()] = share
        return share
    }

    fun listShares(server: SmbServer, refresh: Boolean = false): List<ShareEnum.ShareInfo> {
        if (!refresh) shareCache[server.id]?.let { return it }
        val shares = ShareEnum.listShares(session(server), server.host.trim()).filter { it.isBrowsableDisk }
        shareCache[server.id] = shares
        return shares
    }

    /** Connects (and authenticates) once to check the settings. Returns the shares if listing works. */
    fun test(server: SmbServer): List<ShareEnum.ShareInfo> {
        invalidate(server.id)
        session(server)
        if (server.share.isNotBlank()) {
            share(server, server.share.trim('/'))
            return listOf(ShareEnum.ShareInfo(server.share.trim('/'), 0, ""))
        }
        return runCatching { listShares(server, refresh = true) }.getOrElse {
            // Share listing can be blocked by policy; the login itself worked.
            emptyList()
        }
    }

    fun invalidate(serverId: String) {
        shareCache.remove(serverId)
        entries.remove(serverId)?.let { close(it) }
    }

    private fun close(entry: Entry) {
        runCatching { entry.shares.values.forEach { it.close() } }
        runCatching { entry.session.close() }
        runCatching { entry.connection.close() }
    }

    fun closeAll() {
        entries.keys.toList().forEach { invalidate(it) }
    }
}

/**
 * Sockets with large buffers (good TCP window scaling on fast LANs / Wi-Fi 6) and no Nagle delay
 * for the small request packets of the SMB protocol.
 */
object TunedSocketFactory : SocketFactory() {
    private const val BUFFER = 4 shl 20

    private fun tuned() = Socket().apply {
        receiveBufferSize = BUFFER
        sendBufferSize = BUFFER
        tcpNoDelay = true
        keepAlive = true
        setPerformancePreferences(0, 1, 2)
    }

    override fun createSocket(): Socket = tuned()

    override fun createSocket(host: String, port: Int): Socket =
        tuned().apply { connect(InetSocketAddress(host, port), 10_000) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        tuned().apply { bind(InetSocketAddress(localHost, localPort)); connect(InetSocketAddress(host, port), 10_000) }

    override fun createSocket(host: InetAddress, port: Int): Socket =
        tuned().apply { connect(InetSocketAddress(host, port), 10_000) }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        tuned().apply { bind(InetSocketAddress(localAddress, localPort)); connect(InetSocketAddress(address, port), 10_000) }
}
