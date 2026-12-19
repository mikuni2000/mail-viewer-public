package com.example.mailapp.service

import com.example.mailapp.dto.LoginHistoryEntry
import com.example.mailapp.service.cache.LoginHistoryRepository
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.util.UUID

/**
 * アカウントをキーにしたログイン履歴の記録・参照を担当するサービス。
 */
@Service
class LoginHistoryService(
    private val repository: LoginHistoryRepository
) {
    fun recordMailLogin(
        serverId: String,
        username: String,
        authType: String,
        provider: String?,
        success: Boolean,
        reason: String?,
        request: HttpServletRequest?
    ) {
        val normalizedUser = username.trim().lowercase()
        val normalizedServer = serverId.trim().ifBlank { "default" }
        if (normalizedUser.isBlank()) return
        val accountKey = "$normalizedServer:$normalizedUser"
        recordEvent(accountKey, authType, provider, success, reason, request)
    }

    fun recordAppLogin(
        appUserId: String,
        provider: String?,
        success: Boolean,
        reason: String?,
        request: HttpServletRequest?
    ) {
        val trimmed = appUserId.trim()
        if (trimmed.isBlank()) return
        recordEvent("app:$trimmed", "OIDC", provider, success, reason, request)
    }

    fun getHistory(accountKey: String, limit: Int = 100): List<LoginHistoryEntry> =
        repository.findRecent(accountKey, limit)

    fun ttlDays(): Long = repository.ttlDays()

    fun storageType(): String = repository.storageType()

    private fun recordEvent(
        accountKey: String,
        authType: String,
        provider: String?,
        success: Boolean,
        reason: String?,
        request: HttpServletRequest?
    ) {
        try {
            val entry = LoginHistoryEntry(
                id = UUID.randomUUID().toString(),
                timestamp = System.currentTimeMillis(),
                success = success,
                authType = authType,
                provider = provider?.takeIf { it.isNotBlank() },
                ipAddress = extractClientIp(request),
                clientInfo = parseClientInfo(request?.getHeader("User-Agent")),
                reason = if (success) null else reason?.takeIf { it.isNotBlank() }
            )
            repository.record(accountKey, entry)
        } catch (e: Exception) {
            log.warn("Failed to record login history for key [{}]: {}", accountKey, e.message)
        }
    }

    fun extractClientIp(request: HttpServletRequest?): String {
        if (request == null) return ""
        val forwarded = request.getHeader("X-Forwarded-For")
        if (!forwarded.isNullOrBlank()) {
            val firstIp = forwarded.split(",").firstOrNull()?.trim()
            if (!firstIp.isNullOrBlank()) return firstIp
        }
        return request.remoteAddr?.trim() ?: ""
    }

    fun parseClientInfo(userAgent: String?): String {
        if (userAgent.isNullOrBlank()) return "不明"
        val ua = userAgent.lowercase()
        val browser = when {
            ua.contains("edg/") || ua.contains("edge/") -> "Edge"
            ua.contains("opr/") || ua.contains("opera") -> "Opera"
            ua.contains("chrome/") || ua.contains("crios/") -> "Chrome"
            ua.contains("firefox/") || ua.contains("fxios/") -> "Firefox"
            ua.contains("safari/") -> "Safari"
            ua.contains("curl/") -> "curl"
            else -> "その他"
        }
        val os = when {
            ua.contains("iphone") || ua.contains("ipad") || ua.contains("ipod") -> "iOS"
            ua.contains("android") -> "Android"
            ua.contains("windows") -> "Windows"
            ua.contains("mac os x") || ua.contains("macintosh") -> "macOS"
            ua.contains("linux") -> "Linux"
            else -> ""
        }
        return if (os.isNotEmpty()) "$browser / $os" else browser
    }

    companion object {
        private val log = LoggerFactory.getLogger(LoginHistoryService::class.java)
    }
}
