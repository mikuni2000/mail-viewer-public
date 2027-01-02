package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * メール送信・下書き保存リクエスト DTO
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class SendMailRequest(
    val to: List<String> = emptyList(),
    val cc: List<String> = emptyList(),
    val bcc: List<String> = emptyList(),
    val subject: String = "",
    val textBody: String? = null,
    val htmlBody: String? = null,
    val inReplyTo: String? = null,
    val references: String? = null,
    val fromName: String? = null,
    val draftUid: Long? = null,
    val draftFolder: String? = null
)
