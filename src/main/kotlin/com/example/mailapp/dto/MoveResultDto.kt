package com.example.mailapp.dto

/**
 * メッセージ移動（RFC 6851 MOVE + RFC 4315 COPYUID）の処理結果DTO。
 * ThreadLocal を介さず移動先で採番された新UID一覧（destUids）を明示的に返却します。
 */
@JvmRecord
data class MoveResultDto(
    val success: Boolean,
    val count: Int,
    val targetFolder: String?,
    val destUids: List<Long> = emptyList()
)
