package com.example.mailapp.service

/**
 * ユーザーのログアウト（通常・アカウント単位・Back-Channel Logout・セッション失効）を通知するイベント。
 * IMAP コネクションプールが有効な場合、該当ユーザーの待機接続を即時クローズするために使用する。
 */
data class ImapUserLogoutEvent(
    val serverId: String?,
    val username: String?
)
