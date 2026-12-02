package app.pyxis.files.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.PipeShare
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.EnumSet

/**
 * Lists the shares of a server with a minimal DCE/RPC client for the SRVSVC interface
 * (NetrShareEnum, level 1) over the `\PIPE\srvsvc` named pipe - the same call Windows Explorer
 * uses. Implemented by hand to avoid a multi-megabyte RPC library.
 */
object ShareEnum {
    data class ShareInfo(val name: String, val type: Int, val remark: String) {
        /** Disk shares only, without hidden admin shares like C$ or IPC$. */
        val isBrowsableDisk: Boolean get() = (type and 0xFFFF) == STYPE_DISKTREE && !name.endsWith("$")
    }

    private const val STYPE_DISKTREE = 0
    private const val PTYPE_REQUEST = 0
    private const val PTYPE_RESPONSE = 2
    private const val PTYPE_FAULT = 3
    private const val PTYPE_BIND = 11
    private const val PTYPE_BIND_ACK = 12
    private const val PFC_FIRST = 0x01
    private const val PFC_LAST = 0x02
    private const val MAX_FRAG = 4280

    private val SRVSVC_UUID = "4b324fc8-1670-01d3-1278-5a47bf6ee188"
    private val NDR_UUID = "8a885d04-1ceb-11c9-9fe8-08002b104860"

    fun listShares(session: Session, host: String): List<ShareInfo> {
        val ipc = session.connectShare("IPC$") as PipeShare
        try {
            val pipe = ipc.open(
                "srvsvc", SMB2ImpersonationLevel.Impersonation,
                EnumSet.of(AccessMask.FILE_READ_DATA, AccessMask.FILE_WRITE_DATA, AccessMask.FILE_READ_ATTRIBUTES, AccessMask.SYNCHRONIZE),
                null, EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                SMB2CreateDisposition.FILE_OPEN, null
            )
            pipe.use {
                val ack = it.transact(buildBind(1))
                checkHeader(ack, PTYPE_BIND_ACK)
                val first = it.transact(buildShareEnumRequest(2, host))
                val stub = ByteArrayOutputStream()
                var frag = first
                while (true) {
                    val ptype = frag[2].toInt()
                    if (ptype == PTYPE_FAULT) throw IllegalStateException("RPC fault")
                    checkHeader(frag, PTYPE_RESPONSE)
                    val fragLen = u16(frag, 8)
                    stub.write(frag, 24, fragLen - 24)
                    if (frag[3].toInt() and PFC_LAST != 0) break
                    val buf = ByteArray(MAX_FRAG * 2)
                    val n = it.read(buf)
                    frag = buf.copyOf(n)
                }
                return parseShareEnumResponse(stub.toByteArray())
            }
        } finally {
            runCatching { ipc.close() }
        }
    }

    private fun checkHeader(pdu: ByteArray, expected: Int) {
        require(pdu.size >= 16 && pdu[0].toInt() == 5) { "Not a DCE/RPC PDU" }
        val type = pdu[2].toInt()
        if (type != expected) throw IllegalStateException("Unexpected RPC packet type $type")
    }

    private fun u16(b: ByteArray, off: Int) = (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun header(buf: ByteBuffer, type: Int, fragLen: Int, callId: Int) {
        buf.put(5).put(0).put(type.toByte()).put((PFC_FIRST or PFC_LAST).toByte())
        buf.put(0x10).put(0).put(0).put(0)
        buf.putShort(fragLen.toShort()).putShort(0).putInt(callId)
    }

    private fun putUuid(buf: ByteBuffer, uuid: String) {
        val hex = uuid.replace("-", "")
        val bytes = ByteArray(16) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        // First three fields are little-endian, the rest is kept as is.
        buf.put(bytes[3]).put(bytes[2]).put(bytes[1]).put(bytes[0])
        buf.put(bytes[5]).put(bytes[4])
        buf.put(bytes[7]).put(bytes[6])
        buf.put(bytes, 8, 8)
    }

    fun buildBind(callId: Int): ByteArray {
        val len = 72
        val buf = ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN)
        header(buf, PTYPE_BIND, len, callId)
        buf.putShort(MAX_FRAG.toShort()).putShort(MAX_FRAG.toShort()).putInt(0)
        buf.put(1).put(0).putShort(0) // one context element
        buf.putShort(0).put(1).put(0) // context id 0, one transfer syntax
        putUuid(buf, SRVSVC_UUID); buf.putShort(3).putShort(0)
        putUuid(buf, NDR_UUID); buf.putInt(2)
        return buf.array()
    }

    private fun putNdrString(buf: ByteBuffer, s: String) {
        val chars = s.length + 1
        buf.putInt(chars).putInt(0).putInt(chars)
        s.forEach { buf.putChar(it) }
        buf.putChar('\u0000')
        while (buf.position() % 4 != 0) buf.put(0)
    }

    fun buildShareEnumRequest(callId: Int, host: String): ByteArray {
        val stub = ByteBuffer.allocate(256 + host.length * 2).order(ByteOrder.LITTLE_ENDIAN)
        stub.putInt(0x00020000)                  // ServerName: unique pointer
        putNdrString(stub, "\\\\" + host)
        stub.putInt(1)                           // InfoStruct.Level
        stub.putInt(1)                           // union discriminant
        stub.putInt(0x00020004)                  // pointer to SHARE_INFO_1_CONTAINER
        stub.putInt(0)                           // EntriesRead
        stub.putInt(0)                           // Buffer = NULL
        stub.putInt(-1)                          // PreferedMaximumLength = MAX
        stub.putInt(0x00020008)                  // ResumeHandle pointer
        stub.putInt(0)                           // ResumeHandle value
        val stubLen = stub.position()
        val len = 24 + stubLen
        val buf = ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN)
        header(buf, PTYPE_REQUEST, len, callId)
        buf.putInt(stubLen).putShort(0).putShort(15) // alloc hint, context id, opnum NetrShareEnum
        buf.put(stub.array(), 0, stubLen)
        return buf.array()
    }

    fun parseShareEnumResponse(stub: ByteArray): List<ShareInfo> {
        val b = ByteBuffer.wrap(stub).order(ByteOrder.LITTLE_ENDIAN)
        b.int // level
        b.int // discriminant
        if (b.int == 0) return emptyList() // container pointer
        val count = b.int
        if (b.int == 0 || count == 0) return emptyList() // buffer pointer
        val max = b.int
        data class Raw(val namePtr: Int, val type: Int, val remarkPtr: Int)
        val raws = (0 until max).map { Raw(b.int, b.int, b.int) }
        fun readString(): String {
            val maxCount = b.int
            b.int // offset
            val actual = b.int
            val sb = StringBuilder()
            repeat(actual) { sb.append(b.char) }
            if (maxCount > actual) b.position(b.position() + (maxCount - actual) * 2)
            while (b.position() % 4 != 0) b.get()
            return sb.toString().trimEnd('\u0000')
        }
        return raws.take(count).map { r ->
            val name = if (r.namePtr != 0) readString() else ""
            val remark = if (r.remarkPtr != 0) readString() else ""
            ShareInfo(name, r.type, remark)
        }
    }
}
