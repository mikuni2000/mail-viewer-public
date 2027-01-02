package com.example.mailapp.dto

import java.io.IOException
import java.io.InputStream

/**
 * 添付ファイルのストリーミングダウンロード用DTO
 */
@JvmRecord
data class AttachmentStream(
    val fileName: String?,
    val contentType: String?,
    val inputStream: InputStream?
) : AutoCloseable {
    @Throws(IOException::class)
    override fun close() {
        inputStream?.close()
    }
}
