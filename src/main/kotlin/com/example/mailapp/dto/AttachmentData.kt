package com.example.mailapp.dto

@JvmRecord
data class AttachmentData(
    val fileName: String?,
    val contentType: String?,
    val data: ByteArray?
)
