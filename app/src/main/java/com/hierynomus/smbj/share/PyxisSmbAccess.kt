package com.hierynomus.smbj.share

import com.hierynomus.mssmb2.messages.SMB2ReadResponse
import java.util.concurrent.Future

/**
 * Bridge to smbj internals that are package-private but essential for fast transfers:
 * asynchronous (pipelined) reads and the negotiated buffer sizes of a share.
 */
object PyxisSmbAccess {
    fun readAsync(file: File, offset: Long, length: Int): Future<SMB2ReadResponse> = file.readAsync(offset, length)

    fun readBufferSize(share: Share): Int = share.readBufferSize

    fun writeBufferSize(share: Share): Int = share.writeBufferSize
}
