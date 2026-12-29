package com.example.mailapp.service.cache

import java.time.Duration

/**
 * アカウントごとのフォルダー uidNext と自身の MOVE/振り分け移動先 UID の保管ストア。
 */
interface NewMailStateStore {
    fun loadUidNextMap(accountKey: String): Map<String, Long>
    fun saveUidNextMap(accountKey: String, entries: Map<String, Long>, ttl: Duration)
    fun getUidNextEntry(accountKey: String, folderFullName: String): Long?
    fun addMovedUids(accountKey: String, folderFullName: String, uids: Collection<Long>, ttl: Duration)
    fun loadMovedUids(accountKey: String, folderFullName: String): Set<Long>
    fun deleteMovedUids(accountKey: String, folderFullName: String)
    fun pruneMovedUids(accountKey: String, folderFullName: String, currentUidNext: Long)
    fun storageType(): String
}
