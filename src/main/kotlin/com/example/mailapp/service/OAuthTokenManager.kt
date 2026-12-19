package com.example.mailapp.service

import com.example.mailapp.config.OAuthProperties
import com.example.mailapp.dto.AppUserSession
import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.SessionAccountResolver
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import org.springframework.web.util.UriComponentsBuilder
import java.nio.charset.StandardCharsets

/**
 * OAuth2 / OIDC トークンのリフレッシュ、失効、および End-Session URL 構築を担当するサポートクラス。
 */
internal class OAuthTokenManager(
    private val oauthProperties: OAuthProperties,
    private val accountResolver: SessionAccountResolver,
    private val httpExchange: OAuthBffService.OAuthHttpExchange,
    private val vaultService: MailAccountVaultService?,
    private val jwtVerifier: OAuthJwtVerifier
) {

    fun buildEndSessionUrl(appUser: AppUserSession, request: HttpServletRequest?): String? {
        val cfg = oauthProperties.enabledProviders()[appUser.providerId] ?: return null
        val endSessionUri = cfg.endSessionUri.trim()
        if (endSessionUri.isEmpty()) return null

        val builder = UriComponentsBuilder.fromUriString(endSessionUri)
            .queryParam("client_id", cfg.clientId)
        val idToken = appUser.encryptedIdToken?.let { accountResolver.passwordCrypto.decrypt(it) }
        if (!idToken.isNullOrBlank()) {
            builder.queryParam("id_token_hint", idToken)
        }
        if (request != null) {
            val postLogoutUri = ServletUriComponentsBuilder.fromRequestUri(request)
                .replacePath("/")
                .replaceQuery(null)
                .build()
                .toUriString()
            builder.queryParam("post_logout_redirect_uri", postLogoutUri)
        }
        return builder.build().encode(StandardCharsets.UTF_8).toUriString()
    }

    fun revokeAppUserTokens(appUser: AppUserSession) {
        val cfg = oauthProperties.enabledProviders()[appUser.providerId] ?: return
        val token = appUser.encryptedRefreshToken?.let { accountResolver.passwordCrypto.decrypt(it) }
            ?: appUser.encryptedAccessToken?.let { accountResolver.passwordCrypto.decrypt(it) }
            ?: return
        postRevocation(cfg, token, "OIDC app userId=${appUser.userId}")
    }

    fun revokeAccountTokens(account: UserAccountSession) {
        if (!account.authType.equals(OAuthBffService.AUTH_TYPE_OAUTH2, ignoreCase = true)) {
            return
        }
        val providerId = account.oauthProvider ?: return
        val cfg = oauthProperties.enabledProviders()[providerId] ?: return
        val token = account.encryptedRefreshToken?.let { accountResolver.passwordCrypto.decrypt(it) }
            ?: accountResolver.decryptPassword(account)
            ?: return
        postRevocation(cfg, token, "OAuth account=${account.id}")
    }

    private fun postRevocation(cfg: OAuthProperties.ProviderConfig, token: String, logContext: String) {
        val revocationUri = cfg.revocationUri.trim()
        if (revocationUri.isEmpty()) return
        try {
            val params = LinkedHashMap<String, String>()
            params["token"] = token
            if (cfg.clientId.isNotBlank()) params["client_id"] = cfg.clientId
            if (cfg.clientSecret.isNotBlank()) params["client_secret"] = cfg.clientSecret
            httpExchange.postForm(revocationUri, params)
        } catch (e: Exception) {
            log.debug("Ignored token revocation failure for {}: {}", logContext, e.message)
        }
    }

    fun refreshIfNeeded(
        account: UserAccountSession,
        session: HttpSession,
        appUser: AppUserSession?
    ): Boolean {
        val now = System.currentTimeMillis()
        if (account.tokenExpiresAt > 0 && now < account.tokenExpiresAt - REFRESH_SKEW_MS) {
            return true
        }
        val providerId = account.oauthProvider
        val cfg = providerId?.let { oauthProperties.enabledProviders()[it] }
        val encRefresh = account.encryptedRefreshToken
        val refreshToken = encRefresh?.let { accountResolver.passwordCrypto.decrypt(it) }

        if (cfg == null || refreshToken.isNullOrBlank()) {
            log.warn("Cannot refresh OAuth token (missing provider or refresh token): account={}", account.id)
            evictAccountFromSession(account.id, session)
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
            if (resp.statusCode !in 200..299) {
                log.warn("OAuth token refresh rejected: account={}, status={}", account.id, resp.statusCode)
                evictAccountFromSession(account.id, session)
                return false
            }

            val tokenJson = jwtVerifier.parseJsonMap(resp.body)
            val newAccess = tokenJson["access_token"]?.toString()?.takeIf { it.isNotBlank() }
            if (newAccess == null) {
                evictAccountFromSession(account.id, session)
                return false
            }
            val newRefresh = tokenJson["refresh_token"]?.toString()?.takeIf { it.isNotBlank() }
            val expiresIn = (tokenJson["expires_in"] as? Number)?.toLong() ?: DEFAULT_EXPIRES_IN_SECONDS

            account.encryptedPassword = accountResolver.encryptPassword(newAccess)
            if (newRefresh != null) {
                account.encryptedRefreshToken = accountResolver.encryptPassword(newRefresh)
            }
            account.tokenExpiresAt = System.currentTimeMillis() + expiresIn * 1000L

            val accounts = accountResolver.getAccountsMap(session)
            val accountId = account.id
            if (accountId != null) {
                accounts[accountId] = account
                session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)
                val activeId = session.getAttribute(SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID) as? String
                if (activeId == null || activeId == accountId) {
                    accountResolver.setActiveAccountInSession(session, account)
                }
                if (appUser != null) {
                    vaultService?.saveAccounts(appUser.userId, accounts)
                }
            }
            log.info("Refreshed OAuth access token: account={}", account.id)
            true
        } catch (e: Exception) {
            log.warn("OAuth token refresh failed with exception: account={}, error={}", account.id, e.message)
            evictAccountFromSession(account.id, session)
            false
        }
    }

    private fun evictAccountFromSession(accountId: String?, session: HttpSession) {
        if (accountId == null) return
        try {
            val accounts = accountResolver.getAccountsMap(session)
            accounts.remove(accountId)
            if (accounts.isEmpty()) {
                session.invalidate()
            } else {
                session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)
                val activeId = session.getAttribute(SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID) as? String
                if (accountId == activeId) {
                    val next = accounts.values.first()
                    accountResolver.setActiveAccountInSession(session, next)
                }
            }
        } catch (ignored: IllegalStateException) {
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(OAuthTokenManager::class.java)
        private const val REFRESH_SKEW_MS = 60_000L
        private const val DEFAULT_EXPIRES_IN_SECONDS = 3600L
    }
}
