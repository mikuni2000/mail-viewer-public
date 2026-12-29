package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
@JvmRecord
data class DomainAuthDto(
    val authenticated: Boolean,
    val overallStatus: String?,      // PASS, FAIL, WARNING, NONE
    val spf: AuthStatusDto?,
    val dkim: AuthStatusDto?,
    val dmarc: AuthStatusDto?,
    val bimi: AuthStatusDto?,
    val authServId: String?,         // 例: imap.example.com
    val rawHeader: String?           // 生の Authentication-Results ヘッダー
) {
    /**
     * 自サーバーの Authentication-Results に基づき、BIMIロゴの表示資格を満たしているかを判定
     * - dkim が isPass() であること（DKIM必須）
     * - bimi 句が存在する場合は isPass() であること
     * - bimi 句が無い場合は dmarc が isPass() であること
     */
    @get:JsonIgnore
    val isBimiEligible: Boolean
        get() = (dkim?.isPass == true) && (bimi?.isPass ?: (dmarc?.isPass == true))
}
