package com.example.mailapp.dto

/**
 * フォルダー作成・名前変更およびアカウント切り替え用リクエストDTO
 */
@JvmRecord
data class FolderActionRequest(
    val name: String?,
    val oldName: String?,
    val newName: String?,
    val accountId: String?
)
