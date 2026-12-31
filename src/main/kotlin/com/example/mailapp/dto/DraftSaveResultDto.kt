package com.example.mailapp.dto

/**
 * 下書き保存結果 DTO
 */
@JvmRecord
data class DraftSaveResultDto(
    val success: Boolean,
    val folder: String,
    val uid: Long? = null
)
