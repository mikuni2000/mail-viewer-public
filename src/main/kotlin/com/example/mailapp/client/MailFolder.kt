package com.example.mailapp.client

import com.example.mailapp.dto.FolderRole

/**
 * プロトコル非依存のフォルダー情報モデル
 */
interface MailFolder {
    fun fullName(): String?
    fun name(): String?
    fun holdsMessages(): Boolean
    fun messageCount(): Int?
    fun unreadCount(): Int?
    fun uidNext(): Long?
    fun role(): FolderRole?
}
