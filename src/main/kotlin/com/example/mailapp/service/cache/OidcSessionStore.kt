package com.example.mailapp.service.cache

import java.time.Duration

/**
 * OIDC セッション対応付け（sid / sub ⇔ HttpSession ID）と
 * Back-Channel Logout 失効マークの保管ストア。
 */
interface OidcSessionStore {
    fun addMapping(key: String, sessionId: String, ttl: Duration)
    fun popMappings(key: String): Set<String>
    fun markRevoked(key: String, timestamp: Long, ttl: Duration)
    fun getRevokedAt(key: String): Long?
}
