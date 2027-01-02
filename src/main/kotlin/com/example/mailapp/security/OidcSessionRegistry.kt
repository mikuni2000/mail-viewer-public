package com.example.mailapp.security

import com.example.mailapp.service.cache.InMemoryOidcSessionStore
import com.example.mailapp.service.cache.OidcSessionStore
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.session.SessionRepository
import org.springframework.stereotype.Component
import java.time.Duration

/**
 * OIDC の sid / sub と Spring HttpSession ID を対応付け、
 * Back-Channel Logout 受信時に即座にセッション削除および失効マークを行うレジストリ。
 * 保管先は `cache.type` に従い [OidcSessionStore]（Redis / インメモリ）で切り替わる。
 */
@Component
class OidcSessionRegistry @Autowired constructor(
    private val store: OidcSessionStore,
    @Autowired(required = false) private val sessionRepository: SessionRepository<*>? = null
) {
    constructor(sessionRepository: SessionRepository<*>? = null) : this(InMemoryOidcSessionStore(), sessionRepository)

    fun registerSession(providerId: String, sub: String, sid: String?, httpSessionId: String) {
        if (sub.isBlank() || httpSessionId.isBlank()) return
        store.addMapping(subMapKey(providerId, sub), httpSessionId, REGISTRY_TTL)
        if (!sid.isNullOrBlank()) {
            store.addMapping(sidMapKey(providerId, sid), httpSessionId, REGISTRY_TTL)
        }
    }

    fun revokeByBackChannel(providerId: String, sub: String?, sid: String?) {
        val now = System.currentTimeMillis()
        val sessionIds = LinkedHashSet<String>()

        if (!sid.isNullOrBlank()) {
            sessionIds.addAll(store.popMappings(sidMapKey(providerId, sid)))
            store.markRevoked(revokedSidKey(providerId, sid), now, REGISTRY_TTL)
        } else if (!sub.isNullOrBlank()) {
            sessionIds.addAll(store.popMappings(subMapKey(providerId, sub)))
            store.markRevoked(revokedSubKey(providerId, sub), now, REGISTRY_TTL)
        }

        for (sessionId in sessionIds) {
            try {
                sessionRepository?.deleteById(sessionId)
            } catch (e: Exception) {
                log.warn("Failed to delete Spring Session [{}] during back-channel logout: {}", sessionId, e.message)
            }
        }
        log.info(
            "Processed OIDC back-channel revocation: provider={}, hasSid={}, hasSub={}, deletedSessions={}",
            providerId, !sid.isNullOrBlank(), !sub.isNullOrBlank(), sessionIds.size
        )
    }

    fun isRevoked(providerId: String, sub: String, sid: String?, loginTime: Long): Boolean {
        if (!sid.isNullOrBlank()) {
            val revSidAt = store.getRevokedAt(revokedSidKey(providerId, sid))
            if (revSidAt != null) return true
        }
        if (sub.isNotBlank()) {
            val revSubAt = store.getRevokedAt(revokedSubKey(providerId, sub))
            if (revSubAt != null && revSubAt >= loginTime) return true
        }
        return false
    }

    private fun sidMapKey(providerId: String, sid: String): String =
        "mail:oidc:sid:${providerId.trim().lowercase()}:$sid"

    private fun subMapKey(providerId: String, sub: String): String =
        "mail:oidc:sub:${providerId.trim().lowercase()}:$sub"

    private fun revokedSidKey(providerId: String, sid: String): String =
        "mail:oidc:revoked:sid:${providerId.trim().lowercase()}:$sid"

    private fun revokedSubKey(providerId: String, sub: String): String =
        "mail:oidc:revoked:sub:${providerId.trim().lowercase()}:$sub"

    companion object {
        private val log = LoggerFactory.getLogger(OidcSessionRegistry::class.java)
        private val REGISTRY_TTL: Duration = Duration.ofDays(7)
    }
}
