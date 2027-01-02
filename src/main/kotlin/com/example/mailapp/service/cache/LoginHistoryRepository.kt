package com.example.mailapp.service.cache

import com.example.mailapp.dto.LoginHistoryEntry

/**
 * アカウントをキーとしたログイン履歴永続化リポジトリ。
 */
interface LoginHistoryRepository {
    fun record(accountKey: String, entry: LoginHistoryEntry)
    fun findRecent(accountKey: String, limit: Int = 100): List<LoginHistoryEntry>
    fun ttlDays(): Long
    fun storageType(): String
}
