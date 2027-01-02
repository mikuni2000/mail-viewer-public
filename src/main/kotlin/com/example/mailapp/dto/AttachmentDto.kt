package com.example.mailapp.dto

@JvmRecord
data class AttachmentDto(
    val index: Int,
    val fileName: String?,
    val size: Long,
    val contentType: String?
)
