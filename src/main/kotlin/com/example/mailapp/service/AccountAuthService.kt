package com.example.mailapp.service

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailBusyException
import com.example.mailapp.client.MailClientException
import com.example.mailapp.client.MailConnectionClient
import com.example.mailapp.client.MailCredentials
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.controller.ApiStatusException
import com.example.mailapp.controller.BadGatewayException
import com.example.mailapp.controller.RateLimitExceededException
import com.example.mailapp.controller.UnauthorizedException
import com.example.mailapp.dto.AppUserInfoDto
import com.example.mailapp.dto.FolderPatternsDto
import com.example.mailapp.dto.ImapServerConfigDto
import com.example.mailapp.dto.LoginRequest
import com.example.mailapp.dto.LoginResponseDto
import com.example.mailapp.dto.LogoutAccountResponseDto
import com.example.mailapp.dto.LogoutResponseDto
import com.example.mailapp.dto.SessionStatusResponseDto
import com.example.mailapp.dto.SwitchAccountRequest
import com.example.mailapp.dto.SwitchAccountResponseDto
import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.LoginRateLimiter
import com.example.mailapp.security.SessionAccountResolver
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service

/**
 * 認証・セッション内マルチアカウント切り替え・ログアウト処理を担当するサービス。
 */
@Service
class AccountAuthService @Autowired constructor(
    private val imapProperties: ImapProperties,
    private val mailConnectionClient: MailConnectionClient,
    private val accountResolver: SessionAccountResolver,
    @Autowired(required = false) loginRateLimiter: LoginRateLimiter? = null,
    @Autowired(required = false) private val oauthBffService: OAuthBffService? = null,
    @Autowired(required = false) private val vaultService: MailAccountVaultService? = null,
    @Autowired(required = false) private val loginHistoryService: LoginHistoryService? = null,
    @Autowired(required = false) private val eventPublisher: ApplicationEventPublisher? = null
) {
    var loginRateLimiter: LoginRateLimiter = loginRateLimiter ?: LoginRateLimiter()

    fun getStatus(session: HttpSession, aiAnalysisEnabled: Boolean = false): SessionStatusResponseDto {
        val appSessionValid = oauthBffService?.validateAndRefresh(session) ?: true
        val currentAccount = if (appSessionValid) accountResolver.resolveAccount(session) else null
        val accounts = if (appSessionValid) accountResolver.getAccountsMap(session) else LinkedHashMap()
        val appUser = if (appSessionValid) oauthBffService?.getAppUser(session) else null

        val accountList = accountResolver.buildAccountList(accounts)
        val serverList = (imapProperties.servers as List<ImapProperties.ServerConfig>?)?.map { s ->
            ImapServerConfigDto(
                id = s.id,
                host = s.host,
                port = s.port,
                sslEnable = s.isSslEnable
            )
        } ?: emptyList()

        val dmarcSupportDate = (imapProperties.dmarcSupportDate as String?) ?: ""
        val fp = (imapProperties.folderPatterns as ImapProperties.FolderPatterns?) ?: ImapProperties.FolderPatterns()

        return SessionStatusResponseDto(
            loggedIn = currentAccount != null,
            username = currentAccount?.username,
            activeAccountId = currentAccount?.id,
            serverId = currentAccount?.serverId,
            accounts = accountList,
            servers = serverList,
            dmarcSupportDate = dmarcSupportDate,
            archiveFolderPatterns = fp.archivePatterns,
            folderPatterns = FolderPatternsDto(archive = fp.archivePatterns),
            aiAnalysisEnabled = aiAnalysisEnabled,
            oauthProviders = oauthBffService?.listPublicProviders() ?: emptyList(),
            appLoggedIn = appUser != null,
            appUser = appUser?.let {
                AppUserInfoDto(
                    userId = it.userId,
                    providerId = it.providerId,
                    displayName = it.displayName,
                    email = it.email
                )
            }
        )
    }

    fun login(req: LoginRequest, request: HttpServletRequest, session: HttpSession): LoginResponseDto {
        val username = req.username
        val password = req.password
        if (username.isNullOrBlank() || password.isNullOrBlank()) {
            throw IllegalArgumentException("ユーザー名とパスワードを入力してください")
        }

        val serverId = req.serverId?.trim()?.takeIf { it.isNotEmpty() } ?: "default"

        // 大文字小文字や "default" などの別名で試行回数を分散できないよう、解決後のサーバー ID で数える
        val limiterServerId = imapProperties.getServer(serverId).id
        val clientIp = request.remoteAddr
        val retryAfter = loginRateLimiter.retryAfterSeconds(clientIp, limiterServerId, username)
        if (retryAfter > 0) {
            log.warn("Login blocked by rate limiter: ip={}, server={}, retryAfter={}s", clientIp, serverId, retryAfter)
            loginHistoryService?.recordMailLogin(serverId, username, "PASSWORD", null, false, "レート制限", request)
            throw RateLimitExceededException(
                "ログイン試行回数が上限に達しました。しばらくしてから再試行してください",
                retryAfter
            )
        }

        val credentials = MailCredentials.of(serverId, username, password)
        return try {
            val success = mailConnectionClient.testConnection(credentials)
            if (!success) {
                loginHistoryService?.recordMailLogin(serverId, username, "PASSWORD", null, false, "接続失敗", request)
                throw UnauthorizedException("接続に失敗しました")
            }

            loginRateLimiter.recordSuccess(limiterServerId, username)
            try {
                request.changeSessionId()
            } catch (ignored: IllegalStateException) {
            }

            val accounts = accountResolver.getAccountsMap(session)
            val trimmedUsername = username.trim()
            val accountId = "$serverId:${trimmedUsername.lowercase()}"
            val now = System.currentTimeMillis()
            val encPass = accountResolver.encryptPassword(password)
            val newAccount = UserAccountSession(accountId, serverId, trimmedUsername, encPass, now)
            accounts[accountId] = newAccount

            session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)
            accountResolver.setActiveAccountInSession(session, newAccount)

            oauthBffService?.getAppUser(session)?.let { appUser ->
                vaultService?.saveAccounts(appUser.userId, accounts)
            }
            oauthBffService?.registerAppSessionId(session)
            loginHistoryService?.recordMailLogin(serverId, username, "PASSWORD", null, true, null, request)

            LoginResponseDto(
                success = true,
                accountId = accountId,
                username = trimmedUsername,
                serverId = serverId,
                accounts = accountResolver.buildAccountList(accounts)
            )
        } catch (e: MailAuthenticationException) {
            loginRateLimiter.recordFailure(clientIp, limiterServerId, username)
            loginHistoryService?.recordMailLogin(serverId, username, "PASSWORD", null, false, "認証失敗", request)
            log.error("Login failed (auth): {}", e.message, e)
            throw e
        } catch (e: MailBusyException) {
            log.warn("Login rejected (connection limit): {}", e.message)
            throw e
        } catch (e: MailClientException) {
            log.error("Login failed (messaging): {}", e.message, e)
            throw BadGatewayException("メールサーバー接続エラー: ${e.message}")
        } catch (e: ApiStatusException) {
            throw e
        } catch (e: Exception) {
            log.error("Login failed (unexpected): {}", e.message, e)
            throw ApiStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "予期せぬエラーが発生しました: ${e.message}")
        }
    }

    fun switchAccount(body: SwitchAccountRequest?, session: HttpSession): SwitchAccountResponseDto {
        val targetAccountId = body?.accountId
        if (targetAccountId.isNullOrBlank()) {
            throw IllegalArgumentException("切り替え先の accountId を指定してください")
        }
        val accounts = accountResolver.getAccountsMap(session)
        val account = accounts[targetAccountId]
            ?: throw NoSuchElementException("指定されたアカウントが見つかりません")
        accountResolver.setActiveAccountInSession(session, account)

        return SwitchAccountResponseDto(
            success = true,
            activeAccountId = targetAccountId,
            username = account.username,
            serverId = account.serverId,
            accounts = accountResolver.buildAccountList(accounts)
        )
    }

    fun logoutAccount(accountId: String, session: HttpSession): LogoutAccountResponseDto {
        val accounts = accountResolver.getAccountsMap(session)
        if (accounts.isEmpty() || !accounts.containsKey(accountId)) {
            return LogoutAccountResponseDto(success = true, remainingCount = accounts.size)
        }
        if (accounts.size <= 1) {
            throw IllegalArgumentException("最後のアカウントは削除できません。ログアウトをご利用ください")
        }
        val removed = accounts.remove(accountId)
        if (removed != null) {
            oauthBffService?.revokeAccountTokens(removed)
            eventPublisher?.publishEvent(ImapUserLogoutEvent(removed.serverId, removed.username))
        }
        if (accounts.isEmpty()) {
            session.invalidate()
            return LogoutAccountResponseDto(success = true, remainingCount = 0)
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

        return LogoutAccountResponseDto(
            success = true,
            remainingCount = accounts.size,
            activeAccountId = session.getAttribute(SessionAccountResolver.SESSION_ACTIVE_ACCOUNT_ID) as? String,
            accounts = accountResolver.buildAccountList(accounts)
        )
    }

    fun logout(session: HttpSession, request: HttpServletRequest? = null): LogoutResponseDto {
        val accounts = accountResolver.getAccountsMap(session)
        // Vault に残すアカウントのトークンを失効させると次回ログイン時に復元できないため、それ以外だけを失効させる
        val vaultAccountIds = oauthBffService?.getAppUser(session)
            ?.let { vaultService?.loadAccounts(it.userId)?.keys }
            .orEmpty()
        accounts.values.filter { it.id !in vaultAccountIds }.forEach { oauthBffService?.revokeAccountTokens(it) }
        accounts.values.forEach { acc ->
            eventPublisher?.publishEvent(ImapUserLogoutEvent(acc.serverId, acc.username))
        }
        val logoutRedirectUrl = oauthBffService?.buildEndSessionUrl(request, session)
        oauthBffService?.revokeAppUserTokens(session)
        session.invalidate()
        return LogoutResponseDto(
            success = true,
            logoutRedirectUrl = logoutRedirectUrl?.takeIf { it.isNotBlank() }
        )
    }

    companion object {
        private val log = LoggerFactory.getLogger(AccountAuthService::class.java)
    }
}
