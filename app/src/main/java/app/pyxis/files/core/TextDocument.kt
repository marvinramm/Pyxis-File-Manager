package app.pyxis.files.core

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Text of a file plus what is needed to write it back the way it was: encoding, byte order mark and line ends. */
data class TextDocument(val text: String, val charset: Charset, val bom: ByteArray, val lineEnd: String) {

    /** Bytes for [edited] (which uses plain line feeds), or null if the encoding can't hold a character in it. */
    fun encode(edited: String): ByteArray? {
        val withEnds = if (lineEnd == "\n") edited else edited.replace("\n", lineEnd)
        if (!charset.newEncoder().canEncode(withEnds)) return null
        return bom + withEnds.toByteArray(charset)
    }

    fun asUtf8() = copy(charset = Charsets.UTF_8, bom = ByteArray(0))

    companion object {
        /** Larger files are left to other apps, editing them here would be slow. */
        const val MAX_SIZE = 512L shl 10
        private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        private val UTF16LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        private val UTF16BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())

        /** Returns null for binary data. */
        fun decode(bytes: ByteArray): TextDocument? {
            fun starts(p: ByteArray) = bytes.size >= p.size && p.indices.all { bytes[it] == p[it] }
            val (charset, bom) = when {
                starts(UTF8_BOM) -> Charsets.UTF_8 to UTF8_BOM
                starts(UTF16LE_BOM) -> Charsets.UTF_16LE to UTF16LE_BOM
                starts(UTF16BE_BOM) -> Charsets.UTF_16BE to UTF16BE_BOM
                bytes.any { it == 0.toByte() } -> return null
                strict(bytes, Charsets.UTF_8) != null -> Charsets.UTF_8 to ByteArray(0)
                else -> Charset.forName("windows-1252") to ByteArray(0)
            }
            // Every byte must survive a round trip, otherwise saving would damage the file.
            val raw = strict(bytes.copyOfRange(bom.size, bytes.size), charset)
                ?: return strict(bytes, Charsets.ISO_8859_1)?.let { split(it, Charsets.ISO_8859_1, ByteArray(0)) }
            return split(raw, charset, bom)
        }

        private fun split(raw: String, charset: Charset, bom: ByteArray): TextDocument {
            val crlf = raw.split("\r\n").size - 1
            val lf = raw.count { it == '\n' } - crlf
            return if (crlf > lf) TextDocument(raw.replace("\r\n", "\n"), charset, bom, "\r\n") else TextDocument(raw, charset, bom, "\n")
        }

        private fun strict(bytes: ByteArray, charset: Charset): String? = runCatching {
            charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
    }
}
