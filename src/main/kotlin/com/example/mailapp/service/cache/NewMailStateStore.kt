package com.example.mailapp.service.cache

import java.time.Duration

/**
 * アカウントごとに、受信箱をどこまで確認したか（前回確認時の uidNext）を保管するストア。
 */
interface NewMailStateStore {
    /** 未保存なら null。読み取りに失敗したときは、未保存と区別できるよう例外を投げる。 */
    fun loadInboxUidNext(accountKey: String): Long?
    fun saveInboxUidNext(accountKey: String, uidNext: Long, ttl: Duration)
    fun storageType(): String
}
