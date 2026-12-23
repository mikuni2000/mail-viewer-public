package com.example.mailapp.dto

/**
 * メール送信結果 DTO
 */
@JvmRecord
data class SendMailResultDto(
    val success: Boolean,
    val messageId: String? = null,
    val savedToSent: Boolean = false,
    val sentFolder: String? = null,
    val sentUid: Long? = null,
    val warning: String? = null
)
