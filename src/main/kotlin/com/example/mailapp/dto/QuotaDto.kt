package com.example.mailapp.dto

/**
 * IMAP QUOTA (RFC 2087) によるメールボックス容量情報
 */
@JvmRecord
data class QuotaDto(
    val supported: Boolean,
    val usageKb: Long,
    val limitKb: Long,
    val usagePercent: Double
) {
    companion object {
        fun unsupported(): QuotaDto = QuotaDto(false, 0L, 0L, 0.0)
    }
}
