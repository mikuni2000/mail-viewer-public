package com.example.mailapp.service

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailBusyException
import com.example.mailapp.client.MailClient
import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.FolderActionRequest
import com.example.mailapp.dto.LoginRequest
import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.LoginRateLimiter
import com.example.mailapp.security.SessionAccountResolver
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Service

/**
 * 認証・セッション内マルチアカウント切り替え・ログアウト処理を担当するサービス。
 */
@Service
class AccountAuthService @Autowired constructor(
    private val imapProperties: ImapProperties,
    private val mailService: MailClient,
    private val accountResolver: SessionAccountResolver,
    @Autowired(required = false) loginRateLimiter: LoginRateLimiter? = null,
    @Autowired(required = false) private val oauthBffService: OAuthBffService? = null,
    @Autowired(required = false) private val vaultService: MailAccountVaultService? = null,
    @Autowired(required = false) private val loginHistoryService: LoginHistoryService? = null
) {
    var loginRateLimiter: LoginRateLimiter = loginRateLimiter ?: LoginRateLimiter()

    fun getStatus(session: HttpSession, aiAnalysisEnabled: Boolean = false): ResponseEntity<*> {
        val appSessionValid = oauthBffService?.validateAndRefresh(session) ?: true
        val currentAccount = if (appSessionValid) accountResolver.resolveAccount(session) else null
        val accounts = if (appSessionValid) accountResolver.getAccountsMap(session) else LinkedHashMap()
        val appUser = if (appSessionValid) oauthBffService?.getAppUser(session) else null

        val accountList = accountResolver.buildAccountList(accounts)
        val serverList = (imapProperties.servers as List<ImapProperties.ServerConfig>?)?.map { s ->
            mapOf<String, Any?>(
                "id" to s.id,
                "host" to s.host,
                "port" to s.port,
                "sslEnable" to s.isSslEnable
            )
        } ?: emptyList()

        val dmarcSupportDate = (imapProperties.dmarcSupportDate as String?) ?: ""
        val fp = (imapProperties.folderPatterns as ImapProperties.FolderPatterns?) ?: ImapProperties.FolderPatterns()

        val folderPatternsMap = mapOf(
            "archive" to fp.archivePatterns
        )

        val resp = HashMap<String, Any?>()
        resp["loggedIn"] = currentAccount != null
        if (currentAccount != null) {
            resp["username"] = currentAccount.username
            resp["activeAccountId"] = currentAccount.id
            resp["serverId"] = currentAccount.serverId
        }
        resp["accounts"] = accountList
        resp["servers"] = serverList
        resp["dmarcSupportDate"] = dmarcSupportDate
        resp["archiveFolderPatterns"] = fp.archivePatterns
        resp["folderPatterns"] = folderPatternsMap
        resp["aiAnalysisEnabled"] = aiAnalysisEnabled
        resp["oauthProviders"] = oauthBffService?.listPublicProviders() ?: emptyList<Map<String, String>>()
        resp["appLoggedIn"] = appUser != null
        if (appUser != null) {
            resp["appUser"] = mapOf(
                "userId" to appUser.userId,
                "providerId" to appUser.providerId,
                "displayName" to appUser.displayName,
                "email" to appUser.email
            )
        }

        return ResponseEntity.ok(resp)
    }

    fun login(req: LoginRequest, request: HttpServletRequest, session: HttpSession): ResponseEntity<*> {
        val username = req.username
        val password = req.password
        if (username.isNullOrBlank() || password.isNullOrBlank()) {
            return ResponseEntity.badRequest().body(mapOf("error" to "ユーザー名とパスワードを入力してください"))
        }

        val serverId = req.serverId?.trim()?.takeIf { it.isNotEmpty() } ?: "default"

        val clientIp = request.remoteAddr
        val retryAfter = loginRateLimiter.retryAfterSeconds(clientIp, serverId, username)
        if (retryAfter > 0) {
            log.warn("Login blocked by rate limiter: ip={}, server={}, retryAfter={}s", clientIp, serverId, retryAfter)
            loginHistoryService?.recordMailLogin(serverId, username, "PASSWORD", null, false, "レート制限", request)
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", retryAfter.toString())
                .body(mapOf("error" to "ログイン試行回数が上限に達しました。しばらくしてから再試行してください"))
        }

        return try {
            val success = if (isDefaultServer(serverId)) {
                mailService.testConnection(username, password)
            } else {
                mailService.testConnection(serverId, username, password)
            }
            if (!success) {
                loginHistoryService?.recordMailLogin(serverId, username, "PASSWORD", null, false, "接続失敗", request)
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(mapOf("error" to "接続に失敗しました"))
            }

            loginRateLimiter.recordSuccess(serverId, username)
            try {
                request.changeSessionId()
            } catch (ignored: IllegalStateException) {
            }

            val accounts = accountResolver.getAccountsMap(session)
            val accountId = "$serverId:${username.trim().lowercase()}"
            val now = System.currentTimeMillis()
            val encPass = accountResolver.encryptPassword(password)
            val newAccount = UserAccountSession(accountId, serverId, username.trim(), encPass, now)
            accounts[accountId] = newAccount

            session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)
            accountResolver.setActiveAccountInSession(session, newAccount)

            oauthBffService?.getAppUser(session)?.let { appUser ->
                vaultService?.saveAccounts(appUser.userId, accounts)
            }
            oauthBffService?.registerAppSessionId(session)
            loginHistoryService?.recordMailLogin(serverId, username, "PASSWORD", null, true, null, request)

            ResponseEntity.ok(
                mapOf(
                    "success" to true,
                    "accountId" to accountId,
                    "username" to username.trim(),
                    "serverId" to serverId,
                    "accounts" to accountResolver.buildAccountList(accounts)
                )
            )
        } catch (e: MailAuthenticationException) {
            loginRateLimiter.recordFailure(clientIp, serverId, username)
            loginHistoryService?.recordMailLogin(serverId, username, "PASSWORD", null, false, "認証失敗", request)
            log.error("Login failed (auth): {}", e.message, e)
            ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(mapOf("error" to "認証に失敗しました。ユーザー名またはパスワードをご確認ください: ${e.message}"))
        } catch (e: MailBusyException) {
            log.warn("Login rejected (connection limit): {}", e.message)
            ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "5")
                .body(mapOf("error" to (e.message ?: "接続が混雑しています")))
        } catch (e: MailClientException) {
            log.error("Login failed (messaging): {}", e.message, e)
            ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(mapOf("error" to "メールサーバー接続エラー: ${e.message}"))
        } catch (e: Exception) {
            log.error("Login failed (unexpected): {}", e.message, e)
            ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(mapOf("error" to "予期せぬエラーが発生しました: ${e.message}"))
        }
    }

    fun switchAccount(body: FolderActionRequest?, session: HttpSession): ResponseEntity<*> {
        val targetAccountId = body?.accountId
        if (targetAccountId.isNullOrBlank()) {
            return ResponseEntity.badRequest().body(mapOf("error" to "切り替え先の accountId を指定してください"))
        }
        val accounts = accountResolver.getAccountsMap(session)
        val account = accounts[targetAccountId]
            ?: return ResponseEntity.status(HttpStatus.NOT_FOUND).body(mapOf("error" to "指定されたアカウントが見つかりません"))
        accountResolver.setActiveAccountInSession(session, account)

        return ResponseEntity.ok(
            mapOf(
                "success" to true,
                "activeAccountId" to targetAccountId,
                "username" to account.username,
                "serverId" to account.serverId,
                "accounts" to accountResolver.buildAccountList(accounts)
            )
        )
    }

    fun logoutAccount(accountId: String, session: HttpSession): ResponseEntity<*> {
        val accounts = accountResolver.getAccountsMap(session)
        if (accounts.isEmpty() || !accounts.containsKey(accountId)) {
            return ResponseEntity.ok(mapOf("success" to true, "remainingCount" to accounts.size))
        }
        if (accounts.size <= 1) {
            return ResponseEntity.badRequest().body(
                mapOf("error" to "最後のアカウントは削除できません。ログアウトをご利用ください")
            )
        }
        val removed = accounts.remove(accountId)
        if (removed != null) {
            oauthBffService?.revokeAccountTokens(removed)
        }
        if (accounts.isEmpty()) {
            session.invalidate()
            return ResponseEntity.ok(mapOf("success" to true, "remainingCount" to 0))
        }
        session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)
        oauthBffService?.getAppUser(session)?.let { appUser ->
            vaultService?.saveAccounts(appUser.userId, accounts)
        }
        val currentActive = session.getAttribute(SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID) as? String
        if (accountId == currentActive) {
            val newActive = accounts.keys.first()
            accountResolver.setActiveAccountInSession(session, accounts[newActive])
        }

        return ResponseEntity.ok(
            mapOf(
                "success" to true,
                "remainingCount" to accounts.size,
                "activeAccountId" to session.getAttribute(SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID),
                "accounts" to accountResolver.buildAccountList(accounts)
            )
        )
    }

    fun logout(session: HttpSession): ResponseEntity<*> = logout(session, null)

    fun logout(session: HttpSession, request: HttpServletRequest?): ResponseEntity<*> {
        val accounts = accountResolver.getAccountsMap(session)
        accounts.values.forEach { oauthBffService?.revokeAccountTokens(it) }
        val logoutRedirectUrl = oauthBffService?.buildEndSessionUrl(request, session)
        oauthBffService?.revokeAppUserTokens(session)
        session.invalidate()
        val body = LinkedHashMap<String, Any>()
        body["success"] = true
        if (!logoutRedirectUrl.isNullOrBlank()) {
            body["logoutRedirectUrl"] = logoutRedirectUrl
        }
        return ResponseEntity.ok(body)
    }

    private fun isDefaultServer(serverId: String?): Boolean =
        serverId.isNullOrBlank() || "default".equals(serverId, ignoreCase = true)

    companion object {
        private val log = LoggerFactory.getLogger(AccountAuthService::class.java)
    }
}
