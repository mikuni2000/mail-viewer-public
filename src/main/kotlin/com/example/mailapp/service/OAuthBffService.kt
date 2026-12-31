package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.config.OAuthProperties
import com.example.mailapp.dto.AppUserSession
import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.AppSessionValidator
import com.example.mailapp.security.OAuthTokenRefresher
import com.example.mailapp.security.OidcSessionRegistry
import com.example.mailapp.security.SessionAccountResolver
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import tools.jackson.databind.ObjectMapper
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import org.springframework.web.util.UriComponentsBuilder
import java.io.Serializable
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import java.util.Base64

/**
 * RFC 10017 (OAuth 2.0 for Browser-Based Applications) 準拠の Full BFF サービス。
 * - Authorization Code + PKCE (S256) + state + nonce をサーバー側で完結
 * - role=MAIL (Gmail XOAUTH2 等) と role=APP_LOGIN (Keycloak OIDC 入口ログイン + Vault) の両方をサポート
 * - OIDC Back-Channel Logout (JWKS RSA 署名検証) による即時セッション破棄をサポート
 */
@Service
class OAuthBffService @Autowired constructor(
    private val oauthProperties: OAuthProperties,
    private val imapProperties: ImapProperties,
    private val accountResolver: SessionAccountResolver,
    private val objectMapper: ObjectMapper,
    @Autowired(required = false) httpExchange: OAuthHttpExchange? = null,
    @Autowired(required = false) private val vaultService: MailAccountVaultService? = null,
    @Autowired(required = false) private val oidcSessionRegistry: OidcSessionRegistry? = null,
    @Autowired(required = false) private val loginHistoryService: LoginHistoryService? = null,
    @Autowired(required = false) private val eventPublisher: ApplicationEventPublisher? = null
) : OAuthTokenRefresher, AppSessionValidator {

    data class HttpResponseData(val statusCode: Int, val body: String)

    interface OAuthHttpExchange {
        fun postForm(url: String, formParams: Map<String, String>): HttpResponseData
        fun getJson(url: String, bearerToken: String): HttpResponseData
    }

    class DefaultOAuthHttpExchange : OAuthHttpExchange {
        private val client: HttpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build()

        override fun postForm(url: String, formParams: Map<String, String>): HttpResponseData {
            val formBody = formParams.entries.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, StandardCharsets.UTF_8)}=${URLEncoder.encode(v, StandardCharsets.UTF_8)}"
            }
            val req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8))
                .build()
            val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            return HttpResponseData(resp.statusCode(), resp.body() ?: "")
        }

        override fun getJson(url: String, bearerToken: String): HttpResponseData {
            val builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json")
                .GET()
            if (bearerToken.isNotBlank()) {
                builder.header("Authorization", "Bearer $bearerToken")
            }
            val resp = client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
            return HttpResponseData(resp.statusCode(), resp.body() ?: "")
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class PendingOAuthRequest(
        var providerId: String = "",
        var state: String = "",
        var nonce: String = "",
        var codeVerifier: String = "",
        var redirectUri: String = "",
        var returnTo: String = "/",
        var createdAt: Long = 0L
    ) : Serializable {
        companion object {
            private const val serialVersionUID = 1L
        }
    }

    private val httpExchange: OAuthHttpExchange = httpExchange ?: DefaultOAuthHttpExchange()
    private val secureRandom = SecureRandom()
    private val jwtVerifier = OAuthJwtVerifier(this.httpExchange, objectMapper)
    private val tokenManager = OAuthTokenManager(oauthProperties, accountResolver, this.httpExchange, vaultService, jwtVerifier)

    init {
        registerOAuthImapServers()
    }

    final fun registerOAuthImapServers() {
        oauthProperties.enabledProviders().forEach { (id, cfg) ->
            if (cfg.isAppLogin()) return@forEach
            val serverId = toServerId(id)
            val imapHost = cfg.imapHost.trim()
            if (imapHost.isNotEmpty()) {
                imapProperties.registerOAuthServer(
                    serverId,
                    ImapProperties.ServerConfig(
                        id = serverId,
                        host = imapHost,
                        port = cfg.imapPort,
                        isSslEnable = true,
                        isStarttlsEnable = false,
                        defaultFolder = imapProperties.defaultFolder,
                        authservId = cfg.imapAuthservId.trim(),
                        smtpHost = cfg.smtpHost.trim().takeIf { it.isNotEmpty() },
                        smtpPort = cfg.smtpPort,
                        authType = cfg.authMethod.ifBlank { "XOAUTH2" }
                    )
                )
            }
        }
    }

    fun listPublicProviders(): List<com.example.mailapp.dto.OAuthProviderInfoDto> =
        oauthProperties.enabledProviders().entries.map { (id, cfg) ->
            com.example.mailapp.dto.OAuthProviderInfoDto(
                id = id,
                displayName = cfg.displayName.takeIf { it.isNotBlank() } ?: id,
                role = cfg.role
            )
        }

    fun startAuthorization(
        providerId: String,
        returnTo: String?,
        request: HttpServletRequest,
        session: HttpSession
    ): URI {
        val cfg = oauthProperties.enabledProviders()[providerId]
            ?: throw IllegalArgumentException("指定された OAuth プロバイダーは無効または未設定です: $providerId")

        val safeReturnTo = sanitizeReturnTo(returnTo)
        val redirectUri = resolveRedirectUri(providerId, cfg, request)
        val state = randomBase64Url(32)
        val nonce = randomBase64Url(32)
        val codeVerifier = randomBase64Url(48)
        val codeChallenge = sha256Base64Url(codeVerifier)

        val pendingMap = getPendingRequestsMap(session)
        val now = System.currentTimeMillis()
        pendingMap.entries.removeIf { now - it.value.createdAt > PENDING_TTL_MS }
        while (pendingMap.size >= MAX_PENDING_REQUESTS) {
            val oldestKey = pendingMap.entries.minByOrNull { it.value.createdAt }?.key ?: break
            pendingMap.remove(oldestKey)
        }
        pendingMap[state] = PendingOAuthRequest(
            providerId = providerId,
            state = state,
            nonce = nonce,
            codeVerifier = codeVerifier,
            redirectUri = redirectUri,
            returnTo = safeReturnTo,
            createdAt = now
        )
        session.setAttribute(SESSION_PENDING_REQUESTS, pendingMap)

        val builder = UriComponentsBuilder.fromUriString(cfg.authorizationUri)
            .queryParam("response_type", "code")
            .queryParam("client_id", cfg.clientId)
            .queryParam("redirect_uri", redirectUri)
            .queryParam("state", state)
            .queryParam("nonce", nonce)
            .queryParam("code_challenge", codeChallenge)
            .queryParam("code_challenge_method", "S256")
        if (cfg.scopes.isNotBlank()) {
            builder.queryParam("scope", cfg.scopes.trim())
        }
        if (cfg.accessType.isNotBlank()) {
            builder.queryParam("access_type", cfg.accessType.trim())
        }
        if (cfg.prompt.isNotBlank()) {
            builder.queryParam("prompt", cfg.prompt.trim())
        }
        return builder.build().encode(StandardCharsets.UTF_8).toUri()
    }

    fun handleCallback(
        providerId: String,
        code: String?,
        state: String?,
        error: String?,
        errorDescription: String?,
        request: HttpServletRequest,
        session: HttpSession
    ): String {
        val pending = consumePendingRequest(session, state)
        val returnTo = pending?.returnTo ?: "/"

        if (pending == null) {
            log.warn("OAuth callback rejected: invalid or expired state (provider={})", providerId)
            return buildErrorRedirect(returnTo, "OAuth 認証セッションが無効または期限切れです。もう一度お試しください")
        }
        if (!pending.providerId.equals(providerId, ignoreCase = true)) {
            log.warn("OAuth callback rejected: provider mismatch (expected={}, actual={})", pending.providerId, providerId)
            return buildErrorRedirect(returnTo, "OAuth プロバイダーが一致しません")
        }
        if (!error.isNullOrBlank()) {
            val msg = errorDescription?.takeIf { it.isNotBlank() } ?: error
            log.warn("OAuth callback returned error: provider={}, error={}", providerId, error)
            return buildErrorRedirect(returnTo, "OAuth 認証がキャンセルまたは拒否されました: $msg")
        }
        if (code.isNullOrBlank()) {
            return buildErrorRedirect(returnTo, "認可コードが取得できませんでした")
        }

        val cfg = oauthProperties.enabledProviders()[pending.providerId]
            ?: return buildErrorRedirect(returnTo, "指定された OAuth プロバイダーは現在利用できません")

        return try {
            val tokenResp = httpExchange.postForm(
                cfg.tokenUri,
                mapOf(
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "redirect_uri" to pending.redirectUri,
                    "client_id" to cfg.clientId,
                    "client_secret" to cfg.clientSecret,
                    "code_verifier" to pending.codeVerifier
                )
            )
            if (tokenResp.statusCode !in 200..299) {
                log.warn("OAuth token exchange failed: provider={}, status={}", pending.providerId, tokenResp.statusCode)
                return buildErrorRedirect(returnTo, "トークン交換に失敗しました (HTTP ${tokenResp.statusCode})")
            }

            val tokenJson = parseJsonMap(tokenResp.body)
            val accessToken = tokenJson["access_token"]?.toString()?.takeIf { it.isNotBlank() }
                ?: return buildErrorRedirect(returnTo, "アクセストークンがレスポンスに含まれていません")
            val refreshToken = tokenJson["refresh_token"]?.toString()?.takeIf { it.isNotBlank() }
            val expiresIn = (tokenJson["expires_in"] as? Number)?.toLong() ?: DEFAULT_EXPIRES_IN_SECONDS
            val idToken = tokenJson["id_token"]?.toString()?.takeIf { it.isNotBlank() }

            var idClaims: Map<String, Any?> = emptyMap()
            if (idToken != null) {
                idClaims = jwtVerifier.verifyIdTokenOrDecode(pending.providerId, cfg, idToken)
                val claimNonce = idClaims["nonce"]?.toString()
                val requestsOpenId = cfg.scopes.split(Regex("\\s+")).any { it.equals("openid", ignoreCase = true) }
                if (claimNonce != null || requestsOpenId) {
                    if (claimNonce == null || !constantTimeEquals(claimNonce, pending.nonce)) {
                        log.warn("OAuth callback rejected: id_token nonce mismatch (provider={})", pending.providerId)
                        return buildErrorRedirect(returnTo, "ID トークンの nonce 検証に失敗しました")
                    }
                }
            }

            var userInfo: Map<String, Any?> = emptyMap()
            if (cfg.userInfoUri.isNotBlank() &&
                (idClaims["email"] == null || (cfg.isAppLogin() && idClaims["sub"] == null))
            ) {
                val userInfoResp = httpExchange.getJson(cfg.userInfoUri, accessToken)
                if (userInfoResp.statusCode in 200..299) {
                    userInfo = parseJsonMap(userInfoResp.body)
                }
            }

            if (cfg.isAppLogin()) {
                return handleAppLoginCallback(
                    providerId = pending.providerId,
                    idClaims = idClaims,
                    userInfo = userInfo,
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    idToken = idToken,
                    expiresIn = expiresIn,
                    returnTo = returnTo,
                    request = request,
                    session = session
                )
            }

            val email = idClaims["email"]?.toString()?.takeIf { it.isNotBlank() }
                ?: userInfo["email"]?.toString()?.takeIf { it.isNotBlank() }
                ?: return buildErrorRedirect(returnTo, "アカウントのメールアドレスを取得できませんでした")

            try {
                request.changeSessionId()
            } catch (ignored: IllegalStateException) {
            }

            val normalizedEmail = email.trim()
            val serverId = toServerId(pending.providerId)
            val accountId = "$serverId:${normalizedEmail.lowercase()}"
            val now = System.currentTimeMillis()
            val encAccess = accountResolver.encryptPassword(accessToken)
            val encRefresh = refreshToken?.let { accountResolver.encryptPassword(it) }
            val newAccount = UserAccountSession(
                id = accountId,
                serverId = serverId,
                username = normalizedEmail,
                encryptedPassword = encAccess,
                loginTime = now,
                authType = AUTH_TYPE_OAUTH2,
                oauthProvider = pending.providerId,
                encryptedRefreshToken = encRefresh,
                tokenExpiresAt = now + expiresIn * 1000L
            )

            val accounts = accountResolver.getAccountsMap(session)
            accounts[accountId] = newAccount
            session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)
            accountResolver.setActiveAccountInSession(session, newAccount)

            getAppUser(session)?.let { appUser ->
                vaultService?.saveAccounts(appUser.userId, accounts)
                oidcSessionRegistry?.registerSession(appUser.providerId, appUser.sub, appUser.sid, session.id)
            }

            loginHistoryService?.recordMailLogin(
                serverId = serverId,
                username = normalizedEmail,
                authType = AUTH_TYPE_OAUTH2,
                provider = pending.providerId,
                success = true,
                reason = null,
                request = request
            )
            log.info("OAuth BFF login succeeded: provider={}, accountId={}", pending.providerId, accountId)
            returnTo
        } catch (e: Exception) {
            log.error("OAuth callback processing error: provider={}, message={}", pending.providerId, e.message, e)
            buildErrorRedirect(returnTo, "OAuth 認証処理中にエラーが発生しました")
        }
    }

    private fun handleAppLoginCallback(
        providerId: String,
        idClaims: Map<String, Any?>,
        userInfo: Map<String, Any?>,
        accessToken: String,
        refreshToken: String?,
        idToken: String?,
        expiresIn: Long,
        returnTo: String,
        request: HttpServletRequest,
        session: HttpSession
    ): String {
        val sub = idClaims["sub"]?.toString()?.takeIf { it.isNotBlank() }
            ?: userInfo["sub"]?.toString()?.takeIf { it.isNotBlank() }
            ?: return buildErrorRedirect(returnTo, "ユーザー識別子 (sub) を取得できませんでした")
        val sid = idClaims["sid"]?.toString()?.takeIf { it.isNotBlank() }
        val email = idClaims["email"]?.toString()?.takeIf { it.isNotBlank() }
            ?: userInfo["email"]?.toString()?.takeIf { it.isNotBlank() }
        val displayName = idClaims["preferred_username"]?.toString()?.takeIf { it.isNotBlank() }
            ?: userInfo["preferred_username"]?.toString()?.takeIf { it.isNotBlank() }
            ?: idClaims["name"]?.toString()?.takeIf { it.isNotBlank() }
            ?: email
            ?: sub

        try {
            request.changeSessionId()
        } catch (ignored: IllegalStateException) {
        }

        val now = System.currentTimeMillis()
        val appUserId = "${providerId.trim().lowercase()}:$sub"
        val appUser = AppUserSession(
            userId = appUserId,
            providerId = providerId,
            sub = sub,
            sid = sid,
            displayName = displayName,
            email = email,
            encryptedAccessToken = accountResolver.encryptPassword(accessToken),
            encryptedRefreshToken = refreshToken?.let { accountResolver.encryptPassword(it) },
            encryptedIdToken = idToken?.let { accountResolver.encryptPassword(it) },
            tokenExpiresAt = now + expiresIn * 1000L,
            loginTime = now
        )
        session.setAttribute(SESSION_APP_USER, appUser)
        oidcSessionRegistry?.registerSession(providerId, sub, sid, session.id)

        val vaultAccounts = vaultService?.loadAccounts(appUserId) ?: LinkedHashMap()
        if (vaultAccounts.isNotEmpty()) {
            val accounts = accountResolver.getAccountsMap(session)
            accounts.putAll(vaultAccounts)
            session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)
            if (session.getAttribute(SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID) == null) {
                accountResolver.setActiveAccountInSession(session, vaultAccounts.values.first())
            }
        }

        loginHistoryService?.recordAppLogin(
            appUserId = appUserId,
            provider = providerId,
            success = true,
            reason = null,
            request = request
        )
        log.info(
            "OIDC App Login succeeded: provider={}, userId={}, hasSid={}, restoredVaultAccounts={}",
            providerId, appUserId, sid != null, vaultAccounts.size
        )
        return returnTo
    }

    override fun validateAndRefresh(session: HttpSession): Boolean {
        val appUser = getAppUser(session) ?: return true
        if (oidcSessionRegistry?.isRevoked(appUser.providerId, appUser.sub, appUser.sid, appUser.loginTime) == true) {
            log.info("OIDC session revoked by back-channel logout: userId={}", appUser.userId)
            publishLogoutEvents(session)
            invalidateQuietly(session)
            return false
        }

        val now = System.currentTimeMillis()
        val maxLifetime = accountResolver.maxSessionLifetime
        if (appUser.loginTime > 0L && !maxLifetime.isZero && !maxLifetime.isNegative) {
            if (now - appUser.loginTime >= maxLifetime.toMillis()) {
                log.info(
                    "OIDC app session expired due to max lifetime: userId={}, duration={}ms, limit={}ms",
                    appUser.userId, now - appUser.loginTime, maxLifetime.toMillis()
                )
                publishLogoutEvents(session)
                invalidateQuietly(session)
                return false
            }
        }

        if (appUser.tokenExpiresAt <= 0L || now < appUser.tokenExpiresAt - APP_REFRESH_SKEW_MS) {
            return true
        }

        if (appUser.encryptedRefreshToken.isNullOrBlank()) {
            // Google 等で 2 回目以降のログイン時に refresh_token が発行されない場合は、
            // アクセストークン期限で強制ログアウトせずセッション寿命で維持する
            return true
        }

        val cfg = oauthProperties.enabledProviders()[appUser.providerId]
        val refreshToken = appUser.encryptedRefreshToken?.let { accountResolver.passwordCrypto.decrypt(it) }
        if (cfg == null || refreshToken.isNullOrBlank()) {
            log.warn("Cannot refresh OIDC app session token: userId={}", appUser.userId)
            invalidateQuietly(session)
            return false
        }

        return try {
            val resp = httpExchange.postForm(
                cfg.tokenUri,
                mapOf(
                    "grant_type" to "refresh_token",
                    "refresh_token" to refreshToken,
                    "client_id" to cfg.clientId,
                    "client_secret" to cfg.clientSecret
                )
            )
            if (OAuthTokenManager.isTransientFailure(resp.statusCode)) {
                return keepAppSessionAfterTransientFailure(appUser, session, "status=${resp.statusCode}")
            }
            if (resp.statusCode !in 200..299) {
                log.info("OIDC app session refresh rejected (status={}): userId={}", resp.statusCode, appUser.userId)
                invalidateQuietly(session)
                return false
            }
            val tokenJson = parseJsonMap(resp.body)
            val newAccess = tokenJson["access_token"]?.toString()?.takeIf { it.isNotBlank() }
            if (newAccess == null) {
                // GitHub などは拒否を 200 とエラー本文で返すため、更新の拒否として扱う
                log.warn("OIDC app session refresh returned no access token: userId={}", appUser.userId)
                invalidateQuietly(session)
                return false
            }
            val newRefresh = tokenJson["refresh_token"]?.toString()?.takeIf { it.isNotBlank() }
            val expiresIn = (tokenJson["expires_in"] as? Number)?.toLong() ?: DEFAULT_EXPIRES_IN_SECONDS

            appUser.encryptedAccessToken = accountResolver.encryptPassword(newAccess)
            if (newRefresh != null) {
                appUser.encryptedRefreshToken = accountResolver.encryptPassword(newRefresh)
            }
            appUser.tokenExpiresAt = System.currentTimeMillis() + expiresIn * 1000L
            session.setAttribute(SESSION_APP_USER, appUser)
            log.info("Refreshed OIDC app session token: userId={}", appUser.userId)
            true
        } catch (e: IOException) {
            keepAppSessionAfterTransientFailure(appUser, session, e.toString())
        } catch (e: Exception) {
            log.warn("OIDC app session refresh failed: userId={}, error={}", appUser.userId, e.toString())
            invalidateQuietly(session)
            false
        }
    }

    /**
     * 認証サーバーの一時的な障害ではログイン状態を維持し、間隔をおいて更新を再試行する。
     * 最長有効期限と Back-Channel Logout による失効は、この間も有効。
     */
    private fun keepAppSessionAfterTransientFailure(
        appUser: AppUserSession,
        session: HttpSession,
        reason: String
    ): Boolean {
        log.warn("OIDC app session refresh temporarily failed: userId={}, reason={}", appUser.userId, reason)
        appUser.tokenExpiresAt = System.currentTimeMillis() + APP_REFRESH_SKEW_MS + APP_REFRESH_RETRY_MS
        return try {
            session.setAttribute(SESSION_APP_USER, appUser)
            true
        } catch (ignored: IllegalStateException) {
            false // 並行するログアウト等で既に破棄されている
        }
    }

    fun handleBackChannelLogout(providerId: String, logoutToken: String): Boolean {
        val cfg = oauthProperties.enabledProviders()[providerId] ?: return false
        val claims = jwtVerifier.verifyBackChannelLogoutToken(providerId, cfg, logoutToken) ?: return false
        oidcSessionRegistry?.revokeByBackChannel(providerId, claims.sub, claims.sid)
        vaultService?.loadAccounts("${providerId}:${claims.sub}")?.values?.forEach { acc ->
            eventPublisher?.publishEvent(ImapUserLogoutEvent(acc.serverId, acc.username))
        }
        return true
    }

    private fun publishLogoutEvents(session: HttpSession) {
        accountResolver.getAccountsMap(session).values.forEach { acc ->
            eventPublisher?.publishEvent(ImapUserLogoutEvent(acc.serverId, acc.username))
        }
    }

    fun getAppUser(session: HttpSession?): AppUserSession? {
        if (session == null) return null
        val raw = try {
            session.getAttribute(SESSION_APP_USER)
        } catch (e: IllegalStateException) {
            return null
        } ?: return null
        return when (raw) {
            is AppUserSession -> raw
            is Map<*, *> -> AppUserSession(
                userId = raw["userId"]?.toString() ?: "",
                providerId = raw["providerId"]?.toString() ?: "",
                sub = raw["sub"]?.toString() ?: "",
                sid = raw["sid"]?.toString(),
                displayName = raw["displayName"]?.toString() ?: "",
                email = raw["email"]?.toString(),
                encryptedAccessToken = raw["encryptedAccessToken"]?.toString(),
                encryptedRefreshToken = raw["encryptedRefreshToken"]?.toString(),
                encryptedIdToken = raw["encryptedIdToken"]?.toString(),
                tokenExpiresAt = (raw["tokenExpiresAt"] as? Number)?.toLong() ?: 0L,
                loginTime = (raw["loginTime"] as? Number)?.toLong() ?: 0L
            )
            else -> null
        }
    }

    fun registerAppSessionId(session: HttpSession) {
        val appUser = getAppUser(session) ?: return
        oidcSessionRegistry?.registerSession(appUser.providerId, appUser.sub, appUser.sid, session.id)
    }

    fun buildEndSessionUrl(request: HttpServletRequest?, session: HttpSession): String? {
        val appUser = getAppUser(session) ?: return null
        return tokenManager.buildEndSessionUrl(appUser, request)
    }

    fun revokeAppUserTokens(session: HttpSession) {
        val appUser = getAppUser(session) ?: return
        tokenManager.revokeAppUserTokens(appUser)
    }

    override fun refreshIfNeeded(account: UserAccountSession, session: HttpSession): Boolean =
        tokenManager.refreshIfNeeded(account, session, getAppUser(session))

    fun revokeAccountTokens(account: UserAccountSession) {
        tokenManager.revokeAccountTokens(account)
    }

    private fun invalidateQuietly(session: HttpSession) {
        try {
            session.invalidate()
        } catch (ignored: IllegalStateException) {
        }
    }

    private fun consumePendingRequest(session: HttpSession, state: String?): PendingOAuthRequest? {
        if (state.isNullOrBlank()) return null
        val pendingMap = getPendingRequestsMap(session)
        if (pendingMap.isEmpty()) return null
        val matchedKey = pendingMap.keys.firstOrNull { constantTimeEquals(it, state) }
        val pending = matchedKey?.let { pendingMap.remove(it) }
        session.setAttribute(SESSION_PENDING_REQUESTS, pendingMap)
        if (pending == null) return null
        if (System.currentTimeMillis() - pending.createdAt > PENDING_TTL_MS) {
            return null
        }
        return pending
    }

    private fun getPendingRequestsMap(session: HttpSession): MutableMap<String, PendingOAuthRequest> {
        val raw = try {
            session.getAttribute(SESSION_PENDING_REQUESTS)
        } catch (e: IllegalStateException) {
            return LinkedHashMap()
        }
        if (raw !is Map<*, *>) return LinkedHashMap()
        val result = LinkedHashMap<String, PendingOAuthRequest>()
        for ((k, v) in raw) {
            val key = k?.toString() ?: continue
            when (v) {
                is PendingOAuthRequest -> result[key] = v
                is Map<*, *> -> result[key] = PendingOAuthRequest(
                    providerId = v["providerId"]?.toString() ?: "",
                    state = v["state"]?.toString() ?: key,
                    nonce = v["nonce"]?.toString() ?: "",
                    codeVerifier = v["codeVerifier"]?.toString() ?: "",
                    redirectUri = v["redirectUri"]?.toString() ?: "",
                    returnTo = v["returnTo"]?.toString() ?: "/",
                    createdAt = (v["createdAt"] as? Number)?.toLong() ?: 0L
                )
            }
        }
        return result
    }

    private fun resolveRedirectUri(
        providerId: String,
        cfg: OAuthProperties.ProviderConfig,
        request: HttpServletRequest
    ): String {
        val configured = cfg.redirectUri.trim()
        if (configured.isNotEmpty()) {
            return configured
        }
        return ServletUriComponentsBuilder.fromRequestUri(request)
            .replacePath("/api/oauth2/callback/$providerId")
            .replaceQuery(null)
            .build()
            .toUriString()
    }

    internal fun sanitizeReturnTo(returnTo: String?): String {
        val candidate = returnTo?.trim() ?: return "/"
        if (candidate.isEmpty()) return "/"
        if (!candidate.startsWith("/") || candidate.startsWith("//")) return "/"
        if (candidate.indexOf('\\') >= 0 || candidate.indexOf('\r') >= 0 || candidate.indexOf('\n') >= 0) {
            return "/"
        }
        return candidate
    }

    private fun buildErrorRedirect(returnTo: String, message: String): String {
        val encoded = URLEncoder.encode(message, StandardCharsets.UTF_8)
        val sep = if (returnTo.contains("?")) "&" else "?"
        return "${returnTo}${sep}oauthError=${encoded}"
    }

    private fun parseJsonMap(json: String): Map<String, Any?> = jwtVerifier.parseJsonMap(json)

    private fun randomBase64Url(numBytes: Int): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun sha256Base64Url(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(StandardCharsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(StandardCharsets.UTF_8), b.toByteArray(StandardCharsets.UTF_8))

    companion object {
        private val log = LoggerFactory.getLogger(OAuthBffService::class.java)
        const val SESSION_PENDING_REQUESTS = "OAUTH_PENDING_REQUESTS"
        const val SESSION_APP_USER = "APP_OIDC_USER"
        const val AUTH_TYPE_OAUTH2 = "OAUTH2"
        private const val PENDING_TTL_MS = 10 * 60 * 1000L
        private const val MAX_PENDING_REQUESTS = 5
        private const val APP_REFRESH_SKEW_MS = 15_000L
        private const val APP_REFRESH_RETRY_MS = 60_000L
        private const val DEFAULT_EXPIRES_IN_SECONDS = 3600L

        fun toServerId(providerId: String): String = "oauth:${providerId.trim().lowercase()}"
    }
}
