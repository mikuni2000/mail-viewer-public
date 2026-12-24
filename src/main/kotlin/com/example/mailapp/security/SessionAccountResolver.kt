package com.example.mailapp.security

import com.example.mailapp.dto.UserAccountSession
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.time.Duration

/**
 * HttpSession からのマルチアカウント解決、絶対有効期限（24時間）検証、
 * およびパスワード暗号化/復号を一元管理するコンポーネント。
 */
@Component
class SessionAccountResolver private constructor(
    sessionPasswordCrypto: SessionPasswordCrypto?,
    maxSessionLifetime: Duration?,
    private val oauthTokenRefresherSupplier: () -> OAuthTokenRefresher?,
    private val appSessionValidatorSupplier: () -> AppSessionValidator?
) {
    @Autowired
    constructor(
        sessionPasswordCrypto: ObjectProvider<SessionPasswordCrypto>,
        @Value("\${app.session.max-lifetime:24h}") maxSessionLifetime: Duration?,
        oauthTokenRefresher: ObjectProvider<OAuthTokenRefresher>,
        appSessionValidator: ObjectProvider<AppSessionValidator>
    ) : this(
        sessionPasswordCrypto = sessionPasswordCrypto.ifAvailable,
        maxSessionLifetime = maxSessionLifetime,
        oauthTokenRefresherSupplier = { oauthTokenRefresher.ifAvailable },
        appSessionValidatorSupplier = { appSessionValidator.ifAvailable }
    )

    constructor(
        sessionPasswordCrypto: SessionPasswordCrypto?,
        maxSessionLifetime: Duration?
    ) : this(
        sessionPasswordCrypto = sessionPasswordCrypto,
        maxSessionLifetime = maxSessionLifetime,
        oauthTokenRefresherSupplier = { null },
        appSessionValidatorSupplier = { null }
    )

    constructor(
        sessionPasswordCrypto: SessionPasswordCrypto?,
        maxSessionLifetime: Duration?,
        oauthTokenRefresher: OAuthTokenRefresher?
    ) : this(
        sessionPasswordCrypto = sessionPasswordCrypto,
        maxSessionLifetime = maxSessionLifetime,
        oauthTokenRefresherSupplier = { oauthTokenRefresher },
        appSessionValidatorSupplier = { null }
    )

    constructor(
        sessionPasswordCrypto: SessionPasswordCrypto?,
        maxSessionLifetime: Duration?,
        oauthTokenRefresher: OAuthTokenRefresher?,
        appSessionValidator: AppSessionValidator?
    ) : this(
        sessionPasswordCrypto = sessionPasswordCrypto,
        maxSessionLifetime = maxSessionLifetime,
        oauthTokenRefresherSupplier = { oauthTokenRefresher },
        appSessionValidatorSupplier = { appSessionValidator }
    )
    /**
     * 認証・復号済みのアカウントコンテキスト
     */
    @JvmRecord
    data class AuthenticatedAccount(
        val account: UserAccountSession,
        val password: String
    ) {
        fun id(): String? = account.id

        fun serverId(): String? = account.serverId

        fun username(): String? = account.username

        fun isDefaultServer(): Boolean {
            val sid = account.serverId
            return sid.isNullOrBlank() || "default".equals(sid, ignoreCase = true)
        }
    }

    val passwordCrypto: SessionPasswordCrypto = sessionPasswordCrypto ?: SessionPasswordCrypto("")
    val maxSessionLifetime: Duration = if (maxSessionLifetime != null && !maxSessionLifetime.isZero && !maxSessionLifetime.isNegative) {
        maxSessionLifetime
    } else {
        Duration.ofHours(24)
    }

    fun encryptPassword(rawPassword: String?): String? = passwordCrypto.encrypt(rawPassword)

    fun decryptPassword(account: UserAccountSession?): String? {
        val encrypted = account?.encryptedPassword ?: return null
        return passwordCrypto.decrypt(encrypted)
    }

    fun setActiveAccountInSession(session: HttpSession?, acc: UserAccountSession?) {
        if (session == null || acc == null) return
        session.setAttribute(SESSION_ACTIVE_ACCOUNT_ID, acc.id)
        session.setAttribute(SESSION_USER, acc.username)
        session.setAttribute(SESSION_PASS, acc.encryptedPassword)
        session.setAttribute(SESSION_LOGIN_TIME, acc.loginTime)
    }

    fun buildAccountList(accounts: Map<String, UserAccountSession>?): List<com.example.mailapp.dto.AccountSessionDto> {
        if (accounts.isNullOrEmpty()) {
            return emptyList()
        }
        return accounts.values.map { a ->
            com.example.mailapp.dto.AccountSessionDto(
                id = a.id ?: "",
                serverId = a.serverId ?: "",
                username = a.username ?: "",
                authType = a.authType,
                oauthProvider = a.oauthProvider?.takeIf { it.isNotBlank() }
            )
        }
    }

    fun getAccountsMap(session: HttpSession?): MutableMap<String, UserAccountSession> {
        if (session == null) return LinkedHashMap()
        try {
            val obj = session.getAttribute(SESSION_ACCOUNTS)
            if (obj is Map<*, *>) {
                val result = LinkedHashMap<String, UserAccountSession>()
                var converted = false
                for ((rawKey, valObj) in obj) {
                    val key = rawKey.toString()
                    when (valObj) {
                        is UserAccountSession -> result[key] = valObj
                        is Map<*, *> -> {
                            converted = true
                            val id = valObj["id"]?.toString() ?: key
                            val serverId = valObj["serverId"]?.toString() ?: "default"
                            val username = valObj["username"]?.toString() ?: ""
                            val encryptedPassword = valObj["encryptedPassword"]?.toString() ?: ""
                            val loginTime = (valObj["loginTime"] as? Number)?.toLong() ?: 0L
                            val authType = valObj["authType"]?.toString()?.takeIf { it.isNotBlank() } ?: "PASSWORD"
                            val oauthProvider = valObj["oauthProvider"]?.toString()
                            val encryptedRefreshToken = valObj["encryptedRefreshToken"]?.toString()
                            val tokenExpiresAt = (valObj["tokenExpiresAt"] as? Number)?.toLong() ?: 0L
                            result[key] = UserAccountSession(
                                id = id,
                                serverId = serverId,
                                username = username,
                                encryptedPassword = encryptedPassword,
                                loginTime = loginTime,
                                authType = authType,
                                oauthProvider = oauthProvider,
                                encryptedRefreshToken = encryptedRefreshToken,
                                tokenExpiresAt = tokenExpiresAt
                            )
                        }
                    }
                }
                if (converted) {
                    try {
                        session.setAttribute(SESSION_ACCOUNTS, result)
                    } catch (suppressed: Exception) {
                        log.debug("Ignored non-fatal exception in getAccountsMap: {}", suppressed.toString())
                    }
                }
                return result
            }
        } catch (ignored: IllegalStateException) {
        }
        return LinkedHashMap()
    }

    fun resolveAccount(session: HttpSession?): UserAccountSession? =
        resolveAccount(getCurrentHttpRequest(), session)

    /**
     * セッションの状態やログ出力を変更せずに、現在のアクティブアカウントを参照する（デバッグ・情報表示用）。
     */
    fun peekActiveAccount(request: HttpServletRequest?, session: HttpSession?): UserAccountSession? {
        if (session == null) return null
        return try {
            val accounts = getAccountsMap(session)
            var requestedId = request?.getHeader(HEADER_ACCOUNT_ID)
            if (requestedId.isNullOrBlank()) {
                requestedId = request?.getParameter("accountId")
            }
            if (requestedId.isNullOrBlank()) {
                requestedId = session.getAttribute(SESSION_ACTIVE_ACCOUNT_ID) as? String
            }
            var target = when {
                requestedId != null && accounts.containsKey(requestedId) -> accounts[requestedId]
                accounts.isNotEmpty() -> accounts.values.first()
                else -> null
            }
            if (target == null) {
                val legacyUser = session.getAttribute(SESSION_USER) as? String
                val legacyPass = session.getAttribute(SESSION_PASS) as? String
                if (legacyUser != null && legacyPass != null) {
                    var loginTime = (session.getAttribute(SESSION_LOGIN_TIME) as? Number)?.toLong() ?: 0L
                    if (loginTime <= 0) loginTime = session.creationTime
                    target = UserAccountSession("default:$legacyUser", "default", legacyUser, legacyPass, loginTime)
                }
            }
            target
        } catch (e: Exception) {
            null
        }
    }

    fun resolveAccount(request: HttpServletRequest?, session: HttpSession?): UserAccountSession? {
        if (session == null) {
            log.warn(
                "Session resolution failed: session is null (uri={}, hasRequestedSessionId={}, requestedSessionIdValid={})",
                request?.requestURI, request?.requestedSessionId != null, request?.isRequestedSessionIdValid
            )
            return null
        }
        return try {
            val accounts = getAccountsMap(session)
            var requestedId: String? = null
            if (request != null) {
                requestedId = request.getHeader(HEADER_ACCOUNT_ID)
                if (requestedId.isNullOrBlank()) {
                    requestedId = request.getParameter("accountId")
                }
            }
            if (requestedId.isNullOrBlank()) {
                requestedId = session.getAttribute(SESSION_ACTIVE_ACCOUNT_ID) as? String
            }

            var target: UserAccountSession? = when {
                requestedId != null && accounts.containsKey(requestedId) -> accounts[requestedId]
                accounts.isNotEmpty() -> accounts.values.first()
                else -> null
            }

            // 旧形式のセッション（単一アカウント）からのフォールバック互換
            if (target == null) {
                val legacyUser = session.getAttribute(SESSION_USER) as? String
                val legacyPass = session.getAttribute(SESSION_PASS) as? String
                if (legacyUser != null && legacyPass != null) {
                    var loginTime = (session.getAttribute(SESSION_LOGIN_TIME) as? Number)?.toLong() ?: 0L
                    if (loginTime <= 0) loginTime = session.creationTime
                    val targetId = "default:$legacyUser"
                    target = UserAccountSession(targetId, "default", legacyUser, legacyPass, loginTime)
                    accounts[targetId] = target
                    session.setAttribute(SESSION_ACCOUNTS, accounts)
                    session.setAttribute(SESSION_ACTIVE_ACCOUNT_ID, targetId)
                }
            }

            if (target == null) {
                log.warn(
                    "Session resolution failed: no account in session (uri={}, isNew={}, hasRequestedSessionId={}, requestedSessionIdValid={})",
                    request?.requestURI, session.isNew, request?.requestedSessionId != null, request?.isRequestedSessionIdValid
                )
                return null
            }

            // 24時間絶対有効期限の検証（OIDC ログイン時は OIDC セッション全体で一括判定するため、通常ログイン時のみ個別判定）
            val hasAppOidcUser = session.getAttribute(SESSION_APP_OIDC_USER) != null
            val now = System.currentTimeMillis()
            if (!hasAppOidcUser && target.loginTime > 0 && !maxSessionLifetime.isZero && !maxSessionLifetime.isNegative) {
                if (now - target.loginTime >= maxSessionLifetime.toMillis()) {
                    log.info(
                        "Account [{}] expired due to max lifetime: duration={}ms, limit={}ms",
                        target.id, now - target.loginTime, maxSessionLifetime.toMillis()
                    )
                    accounts.remove(target.id)
                    session.setAttribute(SESSION_ACCOUNTS, accounts)
                    if (accounts.isEmpty()) {
                        session.invalidate()
                        return null
                    } else {
                        val newActive = accounts.keys.first()
                        setActiveAccountInSession(session, accounts[newActive])
                        return null
                    }
                }
            }
            target
        } catch (e: IllegalStateException) {
            log.warn(
                "Session resolution failed: IllegalStateException (uri={}, message={})",
                request?.requestURI, e.message
            )
            null
        }
    }

    fun resolveAuthenticatedAccount(session: HttpSession?): AuthenticatedAccount? =
        resolveAuthenticatedAccount(getCurrentHttpRequest(), session, validateAppSession = true)

    fun resolveAuthenticatedAccount(
        request: HttpServletRequest?,
        session: HttpSession?,
        validateAppSession: Boolean = true
    ): AuthenticatedAccount? {
        if (validateAppSession) {
            val validator = appSessionValidatorSupplier()
            if (session != null && validator != null && !validator.validateAndRefresh(session)) {
                log.warn("Session resolution failed: app OIDC session validation failed")
                return null
            }
        }
        val account = resolveAccount(request, session) ?: return null
        val refresher = oauthTokenRefresherSupplier()
        if (account.authType.equals("OAUTH2", ignoreCase = true) && refresher != null && session != null) {
            if (!refresher.refreshIfNeeded(account, session)) {
                log.warn("Session resolution failed: OAuth token refresh failed for account [{}]", account.id)
                return null
            }
        }
        val password = decryptPassword(account)
        if (password == null) {
            log.warn("Session resolution failed: password decryption returned null for account [{}]", account.id)
            return null
        }
        return AuthenticatedAccount(account, password)
    }

    private fun getCurrentHttpRequest(): HttpServletRequest? {
        try {
            val attrs = RequestContextHolder.getRequestAttributes()
            if (attrs is ServletRequestAttributes) {
                return attrs.request
            }
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in getCurrentHttpRequest: {}", suppressed.toString())
        }
        return null
    }

    companion object {
        private val log = LoggerFactory.getLogger(SessionAccountResolver::class.java)

        const val SESSION_USER = "AUTH_USER"
        const val SESSION_PASS = "AUTH_PASS"
        const val SESSION_LOGIN_TIME = "AUTH_LOGIN_TIME"
        const val SESSION_ACCOUNTS = "AUTH_ACCOUNTS"
        const val SESSION_ACTIVE_ACCOUNT_ID = "AUTH_ACTIVE_ACCOUNT_ID"
        const val SESSION_APP_OIDC_USER = "APP_OIDC_USER"
        const val HEADER_ACCOUNT_ID = "X-Account-Id"
    }
}
