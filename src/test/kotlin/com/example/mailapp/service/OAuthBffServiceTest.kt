package com.example.mailapp.service

import com.example.mailapp.client.MailConnectionClient
import com.example.mailapp.config.ImapProperties
import com.example.mailapp.config.OAuthProperties
import com.example.mailapp.controller.ServiceUnavailableException
import com.example.mailapp.dto.AppUserSession
import com.example.mailapp.dto.UserAccountSession
import com.example.mailapp.security.OidcSessionRegistry
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.security.SessionPasswordCrypto
import com.example.mailapp.service.cache.InMemoryMailAccountVaultRepository
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpSession
import org.springframework.web.util.UriComponentsBuilder
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.time.Duration
import java.util.Base64

internal class OAuthBffServiceTest {

    private class FakeHttpExchange : OAuthBffService.OAuthHttpExchange {
        val postCalls = mutableListOf<Pair<String, Map<String, String>>>()
        var nextPostResponse = OAuthBffService.HttpResponseData(200, "{}")
        var nextGetResponse = OAuthBffService.HttpResponseData(200, "{}")

        override fun postForm(url: String, formParams: Map<String, String>): OAuthBffService.HttpResponseData {
            postCalls.add(url to formParams)
            return nextPostResponse
        }

        override fun getJson(url: String, bearerToken: String): OAuthBffService.HttpResponseData =
            nextGetResponse
    }

    private fun createOAuthProperties(): OAuthProperties {
        val props = OAuthProperties()
        props.providers["google"] = OAuthProperties.ProviderConfig().apply {
            enabled = true
            displayName = "Google (Gmail)"
            authorizationUri = "https://accounts.google.com/o/oauth2/v2/auth"
            tokenUri = "https://oauth2.googleapis.com/token"
            userInfoUri = "https://openidconnect.googleapis.com/v1/userinfo"
            revocationUri = "https://oauth2.googleapis.com/revoke"
            clientId = "test-client-id"
            clientSecret = "test-client-secret"
            scopes = "openid email https://mail.google.com/"
            imapHost = "imap.gmail.com"
            imapPort = 993
            smtpHost = "smtp.gmail.com"
            smtpPort = 465
            imapAuthservId = "mx.google.com"
            authMethod = "XOAUTH2"
            accessType = "offline"
            prompt = "consent"
        }
        return props
    }

    private fun createResolver(refresher: OAuthBffService? = null): SessionAccountResolver {
        val crypto = SessionPasswordCrypto("test-session-encryption-key-32bytes!!")
        return SessionAccountResolver(crypto, Duration.ofHours(24), refresher)
    }

    private fun encodeFakeJwt(payloadJson: String): String {
        val header = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".toByteArray(StandardCharsets.UTF_8))
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray(StandardCharsets.UTF_8))
        return "$header.$payload.sig"
    }

    @Test
    @DisplayName("PKCE S256・state・nonce を生成し、open redirect を防ぐ")
    fun startAuthorizationGeneratesPkceAndSanitizesReturnTo() {
        val oauthProps = createOAuthProperties()
        val imapProps = ImapProperties()
        val resolver = createResolver()
        val fakeHttp = FakeHttpExchange()
        val service = OAuthBffService(oauthProps, imapProps, resolver, JsonMapper.builder().findAndAddModules().build(), fakeHttp)

        val request = MockHttpServletRequest("GET", "/api/oauth2/authorize/google").apply {
            scheme = "https"
            serverName = "mail.example.com"
            serverPort = 443
        }
        val session = MockHttpSession()

        val authUri = service.startAuthorization("google", "https://evil.example/steal", request, session)
        val params = UriComponentsBuilder.fromUri(authUri).build().queryParams

        assertEquals("code", params.getFirst("response_type"))
        assertEquals("test-client-id", params.getFirst("client_id"))
        assertEquals("S256", params.getFirst("code_challenge_method"))
        assertEquals("https://mail.example.com/api/oauth2/callback/google", params.getFirst("redirect_uri"))
        assertNotNull(params.getFirst("state"))
        assertNotNull(params.getFirst("nonce"))

        @Suppress("UNCHECKED_CAST")
        val pendingMap = session.getAttribute(OAuthBffService.SESSION_PENDING_REQUESTS) as Map<String, OAuthBffService.PendingOAuthRequest>
        val pending = pendingMap.values.first()
        assertEquals("/", pending.returnTo)
        val expectedChallenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(pending.codeVerifier.toByteArray(StandardCharsets.US_ASCII))
        )
        assertEquals(expectedChallenge, params.getFirst("code_challenge"))
        assertEquals("imap.gmail.com", imapProps.getServer("oauth:google").host)
        assertEquals("XOAUTH2", imapProps.getServer("oauth:google").authType)
    }

    @Test
    @DisplayName("コールバック成功時にトークンを暗号化してセッション保存し、セッションIDをローテーションする")
    fun handleCallbackStoresEncryptedTokensAndRotatesSession() {
        val oauthProps = createOAuthProperties()
        val imapProps = ImapProperties()
        val resolver = createResolver()
        val fakeHttp = FakeHttpExchange()
        val service = OAuthBffService(oauthProps, imapProps, resolver, JsonMapper.builder().findAndAddModules().build(), fakeHttp)

        val authReq = MockHttpServletRequest("GET", "/api/oauth2/authorize/google")
        val session = MockHttpSession()
        val oldSessionId = session.id
        val authUri = service.startAuthorization("google", "/mobile?folder=INBOX", authReq, session)
        val authParams = UriComponentsBuilder.fromUri(authUri).build().queryParams
        val state = authParams.getFirst("state")!!
        val nonce = authParams.getFirst("nonce")!!

        val idToken = encodeFakeJwt("""{"email":"Alice@Gmail.com","nonce":"$nonce"}""")
        fakeHttp.nextPostResponse = OAuthBffService.HttpResponseData(
            200,
            """{"access_token":"ya29.access-secret","refresh_token":"1//refresh-secret","expires_in":3600,"id_token":"$idToken"}"""
        )

        val cbReq = MockHttpServletRequest("GET", "/api/oauth2/callback/google").apply {
            setSession(session)
        }
        val redirect = service.handleCallback("google", "auth-code-123", state, null, null, cbReq, session)

        assertEquals("/mobile?folder=INBOX", redirect)
        assertNotEquals(oldSessionId, session.id)

        val resolved = resolver.resolveAuthenticatedAccount(session)
        assertNotNull(resolved)
        assertEquals("oauth:google:alice@gmail.com", resolved!!.id())
        assertEquals("oauth:google", resolved.serverId())
        assertEquals("Alice@Gmail.com", resolved.username())
        assertEquals("ya29.access-secret", resolved.password)
        assertEquals("OAUTH2", resolved.account.authType)
        assertNotEquals("ya29.access-secret", resolved.account.encryptedPassword)
        assertNotNull(resolved.account.encryptedRefreshToken)

        // 同じ state の再利用は拒否される（ワンタイム消費）
        val replayRedirect = service.handleCallback("google", "auth-code-123", state, null, null, cbReq, session)
        assertTrue(replayRedirect.contains("oauthError="))
    }

    @Test
    @DisplayName("nonce 不一致の ID トークンを拒否する")
    fun handleCallbackRejectsNonceMismatch() {
        val service = OAuthBffService(createOAuthProperties(), ImapProperties(), createResolver(), JsonMapper.builder().findAndAddModules().build(), FakeHttpExchange().apply {
            nextPostResponse = OAuthBffService.HttpResponseData(
                200,
                """{"access_token":"ya29.access","expires_in":3600,"id_token":"${encodeFakeJwt("""{"email":"a@gmail.com","nonce":"wrong-nonce"}""")}"}"""
            )
        })

        val session = MockHttpSession()
        val authUri = service.startAuthorization("google", "/", MockHttpServletRequest(), session)
        val state = UriComponentsBuilder.fromUri(authUri).build().queryParams.getFirst("state")!!

        val redirect = service.handleCallback("google", "code", state, null, null, MockHttpServletRequest(), session)
        assertTrue(redirect.contains("oauthError="))
        assertNull(createResolver().resolveAccount(session))
    }

    @Test
    @DisplayName("期限切れ間近のアクセストークンを自動リフレッシュし、失敗時はセッションから削除する")
    fun refreshIfNeededUpdatesTokenAndEvictsOnFailure() {
        val oauthProps = createOAuthProperties()
        val imapProps = ImapProperties()
        val fakeHttp = FakeHttpExchange()
        val crypto = SessionPasswordCrypto("test-session-encryption-key-32bytes!!")
        lateinit var service: OAuthBffService
        val resolver = SessionAccountResolver(crypto, Duration.ofHours(24)) { acc, sess ->
            service.refreshIfNeeded(acc, sess)
        }
        service = OAuthBffService(oauthProps, imapProps, resolver, JsonMapper.builder().findAndAddModules().build(), fakeHttp)

        val session = MockHttpSession()
        val authUri = service.startAuthorization("google", "/", MockHttpServletRequest(), session)
        val params = UriComponentsBuilder.fromUri(authUri).build().queryParams
        val idToken = encodeFakeJwt("""{"email":"u@gmail.com","nonce":"${params.getFirst("nonce")}"}""")
        fakeHttp.nextPostResponse = OAuthBffService.HttpResponseData(
            200,
            """{"access_token":"old-access","refresh_token":"refresh-1","expires_in":3600,"id_token":"$idToken"}"""
        )
        service.handleCallback("google", "c1", params.getFirst("state"), null, null, MockHttpServletRequest().apply { setSession(session) }, session)

        // 期限を過ぎた状態にする
        val accounts = resolver.getAccountsMap(session)
        val acc = accounts.values.first()
        acc.tokenExpiresAt = System.currentTimeMillis() - 1000L
        session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)

        fakeHttp.nextPostResponse = OAuthBffService.HttpResponseData(
            200,
            """{"access_token":"new-access","expires_in":3600}"""
        )
        val refreshed = resolver.resolveAuthenticatedAccount(session)
        assertNotNull(refreshed)
        assertEquals("new-access", refreshed!!.password)

        // 次回リフレッシュ失敗時はアカウント削除＆セッション無効化
        val accounts2 = resolver.getAccountsMap(session)
        accounts2.values.first().tokenExpiresAt = System.currentTimeMillis() - 1000L
        session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts2)
        fakeHttp.nextPostResponse = OAuthBffService.HttpResponseData(400, """{"error":"invalid_grant"}""")

        assertNull(resolver.resolveAuthenticatedAccount(session))
        assertTrue(session.isInvalid)
    }

    @Test
    @DisplayName("ログアウト時にプロバイダーへトークン失効リクエストを送信する")
    fun revokeAccountTokensPostsToRevocationEndpoint() {
        val fakeHttp = FakeHttpExchange()
        val service = OAuthBffService(createOAuthProperties(), ImapProperties(), createResolver(), JsonMapper.builder().findAndAddModules().build(), fakeHttp)
        val resolver = createResolver(service)
        val account = com.example.mailapp.dto.UserAccountSession(
            id = "oauth:google:u@gmail.com",
            serverId = "oauth:google",
            username = "u@gmail.com",
            encryptedPassword = resolver.encryptPassword("acc-tok"),
            loginTime = System.currentTimeMillis(),
            authType = "OAUTH2",
            oauthProvider = "google",
            encryptedRefreshToken = resolver.encryptPassword("ref-tok"),
            tokenExpiresAt = System.currentTimeMillis() + 3600_000L
        )

        service.revokeAccountTokens(account)
        assertEquals(1, fakeHttp.postCalls.size)
        assertEquals("https://oauth2.googleapis.com/revoke", fakeHttp.postCalls[0].first)
        assertEquals("ref-tok", fakeHttp.postCalls[0].second["token"])
    }

    @Test
    @DisplayName("APP_LOGIN (Keycloak) でログイン時に Vault のメールアカウントが自動復元され、トークン更新・Back-Channel Logout が機能する")
    fun appLoginRestoresVaultRefreshesAndHandlesBackChannelLogout() {
        val kpGen = KeyPairGenerator.getInstance("RSA")
        kpGen.initialize(2048)
        val keyPair = kpGen.generateKeyPair()
        val pubKey = keyPair.public as RSAPublicKey
        val nB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(pubKey.modulus.toByteArray())
        val eB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(pubKey.publicExponent.toByteArray())

        val oauthProps = OAuthProperties().apply {
            providers["keycloak"] = OAuthProperties.ProviderConfig().apply {
                enabled = true
                role = "APP_LOGIN"
                displayName = "Keycloak (OIDC)"
                authorizationUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/auth"
                tokenUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/token"
                jwksUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/certs"
                clientId = "mail-viewer-bff"
                clientSecret = "mail-viewer-dev-secret"
                scopes = "openid profile email"
            }
        }
        val crypto = SessionPasswordCrypto("test-session-encryption-key-32bytes!!")
        val mapper = JsonMapper.builder().findAndAddModules().build()
        val vault = MailAccountVaultService(crypto, mapper, InMemoryMailAccountVaultRepository(Duration.ofDays(30)))
        val registry = OidcSessionRegistry()
        val fakeHttp = FakeHttpExchange().apply {
            nextGetResponse = OAuthBffService.HttpResponseData(
                200,
                """{"keys":[{"kty":"RSA","kid":"kid-1","use":"sig","alg":"RS256","n":"$nB64","e":"$eB64"}]}"""
            )
        }

        // 事前に Vault へ IMAP アカウントを保存しておく
        val preSaved = UserAccountSession(
            id = "default:alice@mail.example.com",
            serverId = "default",
            username = "alice@mail.example.com",
            encryptedPassword = crypto.encrypt("imap-pw"),
            loginTime = System.currentTimeMillis(),
            authType = "PASSWORD"
        )
        vault.saveAccounts("keycloak:sub-alice", mapOf(preSaved.id!! to preSaved))

        val resolver = SessionAccountResolver(crypto, Duration.ofHours(24))
        val service = OAuthBffService(oauthProps, ImapProperties(), resolver, mapper, fakeHttp, vault, registry)

        val session = MockHttpSession()
        val authUri = service.startAuthorization("keycloak", "/", MockHttpServletRequest(), session)
        val params = UriComponentsBuilder.fromUri(authUri).build().queryParams
        val expSecNow = (System.currentTimeMillis() / 1000L) + 300L
        val idHeader = Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"alg":"RS256","kid":"kid-1","typ":"JWT"}""".toByteArray(StandardCharsets.UTF_8)
        )
        val idPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"sub":"sub-alice","sid":"sid-999","aud":"mail-viewer-bff","exp":$expSecNow,"preferred_username":"alice","email":"alice@example.com","nonce":"${params.getFirst("nonce")}"}""".toByteArray(StandardCharsets.UTF_8)
        )
        val idSigningInput = "$idHeader.$idPayload"
        val idSigner = Signature.getInstance("SHA256withRSA")
        idSigner.initSign(keyPair.private)
        idSigner.update(idSigningInput.toByteArray(StandardCharsets.US_ASCII))
        val idToken = "$idSigningInput.${Base64.getUrlEncoder().withoutPadding().encodeToString(idSigner.sign())}"
        fakeHttp.nextPostResponse = OAuthBffService.HttpResponseData(
            200,
            """{"access_token":"kc-access-1","refresh_token":"kc-refresh-1","expires_in":60,"id_token":"$idToken"}"""
        )

        val redirect = service.handleCallback(
            "keycloak",
            "kc-code",
            params.getFirst("state"),
            null,
            null,
            MockHttpServletRequest().apply { setSession(session) },
            session
        )
        assertEquals("/", redirect)

        // Vault から IMAP アカウントが自動復元されている
        val restored = resolver.resolveAuthenticatedAccount(session)
        assertNotNull(restored)
        assertEquals("alice@mail.example.com", restored!!.username())
        assertEquals("imap-pw", restored.password)

        // トークン期限切れ前に自動リフレッシュされる
        val appUser = service.getAppUser(session)!!
        appUser.tokenExpiresAt = System.currentTimeMillis() - 1000L
        session.setAttribute(OAuthBffService.SESSION_APP_USER, appUser)
        fakeHttp.nextPostResponse = OAuthBffService.HttpResponseData(
            200,
            """{"access_token":"kc-access-2","refresh_token":"kc-refresh-2","expires_in":60}"""
        )
        assertTrue(service.validateAndRefresh(session))

        // Back-Channel Logout JWT に RSA 署名して送信 → 即時失効
        val bclHeader = Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"alg":"RS256","kid":"kid-1","typ":"JWT"}""".toByteArray(StandardCharsets.UTF_8)
        )
        val expSec = (System.currentTimeMillis() / 1000L) + 120L
        val bclPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"iss":"http://localhost:8180/realms/mail-viewer","aud":"mail-viewer-bff","sub":"sub-alice","sid":"sid-999","exp":$expSec,"events":{"http://schemas.openid.net/event/backchannel-logout":{}}}""".toByteArray(StandardCharsets.UTF_8)
        )
        val signingInput = "$bclHeader.$bclPayload"
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(keyPair.private)
        signer.update(signingInput.toByteArray(StandardCharsets.US_ASCII))
        val sigB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign())

        assertTrue(service.handleBackChannelLogout("keycloak", "$signingInput.$sigB64"))
        assertFalse(service.validateAndRefresh(session))
        assertTrue(session.isInvalid)
    }

    @Test
    @DisplayName("Back-Channel Logout は iss 不一致や exp/iat 欠落を拒否し、鍵ローテーション時は JWKS 再取得で検証する")
    fun backChannelLogoutValidatesIssExpAndRefreshesRotatedJwks() {
        val kpGen = KeyPairGenerator.getInstance("RSA")
        kpGen.initialize(2048)
        val kp1 = kpGen.generateKeyPair()
        val kp2 = kpGen.generateKeyPair()
        val pub1 = kp1.public as RSAPublicKey
        val pub2 = kp2.public as RSAPublicKey

        val oauthProps = OAuthProperties().apply {
            providers["keycloak"] = OAuthProperties.ProviderConfig().apply {
                enabled = true
                role = "APP_LOGIN"
                authorizationUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/auth"
                tokenUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/token"
                jwksUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/certs"
                endSessionUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/logout"
                issuer = "http://localhost:8180/realms/mail-viewer"
                clientId = "mail-viewer-bff"
                clientSecret = "mail-viewer-dev-secret"
                scopes = "openid"
            }
        }
        val jwks1 = """{"keys":[{"kty":"RSA","kid":"kid-1","use":"sig","alg":"RS256","n":"${Base64.getUrlEncoder().withoutPadding().encodeToString(pub1.modulus.toByteArray())}","e":"${Base64.getUrlEncoder().withoutPadding().encodeToString(pub1.publicExponent.toByteArray())}"}]}"""
        val jwks2 = """{"keys":[{"kty":"RSA","kid":"kid-1","use":"sig","alg":"RS256","n":"${Base64.getUrlEncoder().withoutPadding().encodeToString(pub2.modulus.toByteArray())}","e":"${Base64.getUrlEncoder().withoutPadding().encodeToString(pub2.publicExponent.toByteArray())}"}]}"""

        val fakeHttp = FakeHttpExchange().apply {
            nextGetResponse = OAuthBffService.HttpResponseData(200, jwks1)
        }
        val crypto = SessionPasswordCrypto("test-session-encryption-key-32bytes!!")
        val registry = OidcSessionRegistry()
        val service = OAuthBffService(oauthProps, ImapProperties(), SessionAccountResolver(crypto, Duration.ofHours(24)), JsonMapper.builder().findAndAddModules().build(), fakeHttp, null, registry)

        fun signJwt(priv: java.security.PrivateKey, payloadJson: String): String {
            val h = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"RS256","kid":"kid-1"}""".toByteArray(StandardCharsets.UTF_8))
            val p = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadJson.toByteArray(StandardCharsets.UTF_8))
            val input = "$h.$p"
            val s = Signature.getInstance("SHA256withRSA")
            s.initSign(priv)
            s.update(input.toByteArray(StandardCharsets.US_ASCII))
            return "$input.${Base64.getUrlEncoder().withoutPadding().encodeToString(s.sign())}"
        }

        val expSec = (System.currentTimeMillis() / 1000L) + 120L
        // 1. iss 不一致は拒否
        val badIssJwt = signJwt(kp1.private, """{"iss":"https://evil.example","aud":"mail-viewer-bff","sub":"s1","exp":$expSec,"events":{"http://schemas.openid.net/event/backchannel-logout":{}}}""")
        assertFalse(service.handleBackChannelLogout("keycloak", badIssJwt))

        // 2. exp も iat も無いトークンは拒否
        val noTimeJwt = signJwt(kp1.private, """{"iss":"http://localhost:8180/realms/mail-viewer","aud":"mail-viewer-bff","sub":"s1","events":{"http://schemas.openid.net/event/backchannel-logout":{}}}""")
        assertFalse(service.handleBackChannelLogout("keycloak", noTimeJwt))

        // 3. 同じ kid-1 で鍵が kp2 にローテーションされた場合、JWKS を再取得して検証成功する
        fakeHttp.nextGetResponse = OAuthBffService.HttpResponseData(200, jwks2)
        val rotatedJwt = signJwt(kp2.private, """{"iss":"http://localhost:8180/realms/mail-viewer","aud":"mail-viewer-bff","sub":"s1","sid":"sid-rot","exp":$expSec,"events":{"http://schemas.openid.net/event/backchannel-logout":{}}}""")
        assertTrue(service.handleBackChannelLogout("keycloak", rotatedJwt))
        assertTrue(registry.isRevoked("keycloak", "s1", "sid-rot", System.currentTimeMillis() - 1000L))
    }

    @Test
    @DisplayName("RP-Initiated Logout URL の構築と changeSessionId 後のセッション再登録が機能する")
    fun buildEndSessionUrlAndRegisterAppSessionId() {
        val oauthProps = OAuthProperties().apply {
            providers["keycloak"] = OAuthProperties.ProviderConfig().apply {
                enabled = true
                role = "APP_LOGIN"
                authorizationUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/auth"
                tokenUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/token"
                endSessionUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/logout"
                clientId = "mail-viewer-bff"
                clientSecret = "mail-viewer-dev-secret"
                scopes = "openid"
            }
        }
        val crypto = SessionPasswordCrypto("test-session-encryption-key-32bytes!!")
        val deletedIds = mutableListOf<String>()
        val fakeRepo = object : org.springframework.session.SessionRepository<org.springframework.session.MapSession> {
            override fun createSession() = org.springframework.session.MapSession()
            override fun save(session: org.springframework.session.MapSession) {}
            override fun findById(id: String): org.springframework.session.MapSession? = null
            override fun deleteById(id: String) { deletedIds.add(id) }
        }
        val registry = OidcSessionRegistry(fakeRepo)
        val fakeHttp = FakeHttpExchange()
        val service = OAuthBffService(oauthProps, ImapProperties(), SessionAccountResolver(crypto, Duration.ofHours(24)), JsonMapper.builder().findAndAddModules().build(), fakeHttp, null, registry)

        val session = MockHttpSession()
        val authUri = service.startAuthorization("keycloak", "/", MockHttpServletRequest(), session)
        val params = UriComponentsBuilder.fromUri(authUri).build().queryParams
        val idToken = encodeFakeJwt("""{"sub":"sub-1","sid":"sid-1","nonce":"${params.getFirst("nonce")}"}""")
        fakeHttp.nextPostResponse = OAuthBffService.HttpResponseData(200, """{"access_token":"acc","refresh_token":"ref","expires_in":60,"id_token":"$idToken"}""")
        service.handleCallback("keycloak", "c", params.getFirst("state"), null, null, MockHttpServletRequest().apply { setSession(session) }, session)

        // changeSessionId をシミュレートして registerAppSessionId で再登録
        val newId = session.changeSessionId()
        service.registerAppSessionId(session)

        val logoutReq = MockHttpServletRequest("POST", "/api/logout").apply {
            scheme = "http"
            serverName = "localhost"
            serverPort = 8080
        }
        val endSessionUrl = service.buildEndSessionUrl(logoutReq, session)
        assertNotNull(endSessionUrl)
        val endParams = UriComponentsBuilder.fromUriString(endSessionUrl!!).build().queryParams
        assertEquals("mail-viewer-bff", endParams.getFirst("client_id"))
        assertEquals(idToken, endParams.getFirst("id_token_hint"))
        assertEquals("http://localhost:8080/", endParams.getFirst("post_logout_redirect_uri"))

        registry.revokeByBackChannel("keycloak", "sub-1", "sid-1")
        assertTrue(deletedIds.contains(newId))
    }

    @Test
    @DisplayName("OIDC ログイン時はアカウント個別ではなく OIDC セッション全体の 24 時間期限で一括失効する")
    fun appSessionMaxLifetimeEnforcedCollectively() {
        val oauthProps = OAuthProperties().apply {
            providers["keycloak"] = OAuthProperties.ProviderConfig().apply {
                enabled = true
                role = "APP_LOGIN"
                authorizationUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/auth"
                tokenUri = "http://localhost:8180/realms/mail-viewer/protocol/openid-connect/token"
                clientId = "mail-viewer-bff"
                clientSecret = "mail-viewer-dev-secret"
                scopes = "openid"
            }
        }
        val crypto = SessionPasswordCrypto("test-session-encryption-key-32bytes!!")
        val fakeHttp = FakeHttpExchange()
        lateinit var service: OAuthBffService
        val resolver = SessionAccountResolver(
            crypto,
            Duration.ofHours(24),
            null,
            { sess -> service.validateAndRefresh(sess) }
        )
        service = OAuthBffService(oauthProps, ImapProperties(), resolver, JsonMapper.builder().findAndAddModules().build(), fakeHttp)

        val session = MockHttpSession()
        val authUri = service.startAuthorization("keycloak", "/", MockHttpServletRequest(), session)
        val params = UriComponentsBuilder.fromUri(authUri).build().queryParams
        val idToken = encodeFakeJwt("""{"sub":"sub-1","sid":"sid-1","nonce":"${params.getFirst("nonce")}"}""")
        fakeHttp.nextPostResponse = OAuthBffService.HttpResponseData(
            200,
            """{"access_token":"acc","refresh_token":"ref","expires_in":3600,"id_token":"$idToken"}"""
        )
        service.handleCallback("keycloak", "c", params.getFirst("state"), null, null, MockHttpServletRequest().apply { setSession(session) }, session)

        // メールアカウントの loginTime が 25 時間前でも、OIDC セッションが有効なら維持される
        val expiredAccTime = System.currentTimeMillis() - Duration.ofHours(25).toMillis()
        val acc = UserAccountSession(
            id = "default:u@example.com",
            serverId = "default",
            username = "u@example.com",
            encryptedPassword = crypto.encrypt("pw"),
            loginTime = expiredAccTime
        )
        session.setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, linkedMapOf(acc.id!! to acc))
        resolver.setActiveAccountInSession(session, acc)

        assertNotNull(resolver.resolveAuthenticatedAccount(session))
        assertFalse(session.isInvalid)

        // OIDC セッション側の loginTime が 24 時間を超えたらセッションごと一括失効する
        val appUser = service.getAppUser(session)!!
        appUser.loginTime = expiredAccTime
        session.setAttribute(OAuthBffService.SESSION_APP_USER, appUser)

        assertNull(resolver.resolveAuthenticatedAccount(session))
        assertTrue(session.isInvalid)
    }

    @Test
    @DisplayName("refresh_token が未発行の OIDC ログインでは Access Token 期限切れ後も 24 時間以内なら維持される")
    fun appSessionWithoutRefreshTokenSurvivesAccessExpiry() {
        val oauthProps = OAuthProperties().apply {
            providers["google-app"] = OAuthProperties.ProviderConfig().apply {
                enabled = true
                role = "APP_LOGIN"
                authorizationUri = "https://accounts.google.com/o/oauth2/v2/auth"
                tokenUri = "https://oauth2.googleapis.com/token"
                clientId = "test-client-id"
                clientSecret = "test-client-secret"
                scopes = "openid email profile"
            }
        }
        val crypto = SessionPasswordCrypto("test-session-encryption-key-32bytes!!")
        val fakeHttp = FakeHttpExchange()
        val resolver = SessionAccountResolver(crypto, Duration.ofHours(24))
        val service = OAuthBffService(oauthProps, ImapProperties(), resolver, JsonMapper.builder().findAndAddModules().build(), fakeHttp)

        val session = MockHttpSession()
        val authUri = service.startAuthorization("google-app", "/", MockHttpServletRequest(), session)
        val params = UriComponentsBuilder.fromUri(authUri).build().queryParams
        val idToken = encodeFakeJwt("""{"sub":"g-sub-1","email":"u@gmail.com","nonce":"${params.getFirst("nonce")}"}""")
        // refresh_token を含まないレスポンス（Google 2回目以降のログインなど）
        fakeHttp.nextPostResponse = OAuthBffService.HttpResponseData(
            200,
            """{"access_token":"acc-no-refresh","expires_in":3600,"id_token":"$idToken"}"""
        )
        service.handleCallback("google-app", "c", params.getFirst("state"), null, null, MockHttpServletRequest().apply { setSession(session) }, session)

        // Access Token の有効期限（1時間）を過ぎても、24時間以内ならセッションは維持される
        val appUser = service.getAppUser(session)!!
        appUser.tokenExpiresAt = System.currentTimeMillis() - 4 * 3600_000L
        session.setAttribute(OAuthBffService.SESSION_APP_USER, appUser)

        assertTrue(service.validateAndRefresh(session))
        assertFalse(session.isInvalid)
        assertEquals(1, fakeHttp.postCalls.size) // リフレッシュ通信は発生しない
    }

    /** OIDC ログイン済みで、期限切れの Gmail アカウントを 1 件持つ状態 */
    private inner class ExpiredGmailFixture(withAppUser: Boolean = true) {
        val http = FakeHttpExchange()
        val crypto = SessionPasswordCrypto("test-session-encryption-key-32bytes!!")
        val resolver = SessionAccountResolver(crypto, Duration.ofHours(24))
        val vault = MailAccountVaultService(crypto, JsonMapper.builder().findAndAddModules().build(), InMemoryMailAccountVaultRepository(Duration.ofDays(30)))
        val imapProps = ImapProperties()
        val service = OAuthBffService(createOAuthProperties(), imapProps, resolver, JsonMapper.builder().findAndAddModules().build(), http, vault)
        val account = UserAccountSession(
            id = "oauth:google:u@gmail.com",
            serverId = "oauth:google",
            username = "u@gmail.com",
            encryptedPassword = crypto.encrypt("access"),
            loginTime = System.currentTimeMillis(),
            authType = "OAUTH2",
            oauthProvider = "google",
            encryptedRefreshToken = crypto.encrypt("refresh-1"),
            tokenExpiresAt = System.currentTimeMillis() - 1000L
        )
        val session = MockHttpSession().apply {
            setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, linkedMapOf(account.id!! to account))
            resolver.setActiveAccountInSession(this, account)
            if (withAppUser) setAttribute(OAuthBffService.SESSION_APP_USER, AppUserSession(userId = USER_ID, providerId = "keycloak"))
        }

        init {
            vault.saveAccounts(USER_ID, mapOf(account.id!! to account))
        }
    }

    @Test
    fun `メールのトークンが失効してもアプリログインは維持しVaultからも取り除く`() {
        with(ExpiredGmailFixture()) {
            http.nextPostResponse = OAuthBffService.HttpResponseData(400, """{"error":"invalid_grant"}""")

            assertFalse(service.refreshIfNeeded(account, session))
            assertFalse(session.isInvalid)
            assertNotNull(service.getAppUser(session))
            assertNull(resolver.resolveAccount(session))
            assertTrue(vault.loadAccounts(USER_ID).isEmpty())
        }
    }

    @Test
    fun `別端末で更新済みのトークンはVaultから取り除かない`() {
        with(ExpiredGmailFixture()) {
            vault.saveAccounts(USER_ID, mapOf(account.id!! to account.copy(encryptedRefreshToken = crypto.encrypt("refresh-2"))))
            http.nextPostResponse = OAuthBffService.HttpResponseData(400, """{"error":"invalid_grant"}""")

            assertFalse(service.refreshIfNeeded(account, session))
            assertEquals(1, vault.loadAccounts(USER_ID).size)
        }
    }

    @Test
    fun `認証サーバーの一時的な障害ではアカウントもセッションも失わない`() {
        for (withAppUser in listOf(true, false)) {
            with(ExpiredGmailFixture(withAppUser)) {
                http.nextPostResponse = OAuthBffService.HttpResponseData(503, "unavailable")

                assertThrows(ServiceUnavailableException::class.java) { service.refreshIfNeeded(account, session) }
                assertFalse(session.isInvalid)
                assertNotNull(resolver.resolveAccount(session))

                // アクセストークンの期限内なら、そのまま利用を続ける
                account.tokenExpiresAt = System.currentTimeMillis() + 30_000L
                assertTrue(service.refreshIfNeeded(account, session))
            }
        }
    }

    @Test
    fun `OIDCセッションは一時的な障害で維持し拒否されたら破棄する`() {
        with(ExpiredGmailFixture()) {
            fun expireAppToken() = session.setAttribute(
                OAuthBffService.SESSION_APP_USER,
                AppUserSession(
                    userId = USER_ID,
                    providerId = "google",
                    encryptedRefreshToken = crypto.encrypt("app-refresh"),
                    tokenExpiresAt = System.currentTimeMillis() - 1000L
                )
            )
            expireAppToken()
            http.nextPostResponse = OAuthBffService.HttpResponseData(502, "")
            assertTrue(service.validateAndRefresh(session))
            // 障害中にリクエストのたびに更新を試みない
            assertTrue(service.validateAndRefresh(session))
            assertEquals(1, http.postCalls.size)

            expireAppToken()
            http.nextPostResponse = OAuthBffService.HttpResponseData(400, """{"error":"invalid_grant"}""")
            assertFalse(service.validateAndRefresh(session))
            assertTrue(session.isInvalid)
        }
    }

    @Test
    fun `ログアウトではVaultに残すアカウントのトークンを失効させない`() {
        with(ExpiredGmailFixture()) {
            val temporary = account.copy(id = "oauth:google:temp@gmail.com", encryptedRefreshToken = crypto.encrypt("temp-refresh"))
            session.setAttribute(
                SessionAccountResolver.SESSION_ACCOUNTS,
                linkedMapOf(account.id!! to account, temporary.id!! to temporary)
            )
            AccountAuthService(imapProps, mock(MailConnectionClient::class.java), resolver, null, service, vault).logout(session)

            assertEquals(listOf("temp-refresh"), http.postCalls.map { it.second["token"] })
            assertTrue(session.isInvalid)
        }
    }

    @Test
    fun `Gmailアカウントでは正規のauthserv-idだけを信頼する`() {
        val auth = DomainAuthService(ExpiredGmailFixture().imapProps)

        assertTrue(auth.isVerifiedByTrustedServer("mx.google.com; dmarc=pass", "imap.gmail.com"))
        assertFalse(auth.isVerifiedByTrustedServer("imap.example.com; dmarc=pass", "imap.gmail.com"))
    }

    @Test
    fun `200応答でもトークンがなければ更新の拒否として扱う`() {
        val rejected = OAuthBffService.HttpResponseData(200, """{"error":"bad_refresh_token"}""")
        with(ExpiredGmailFixture()) {
            http.nextPostResponse = rejected
            assertFalse(service.refreshIfNeeded(account, session))
            assertNull(resolver.resolveAccount(session))
            assertNotNull(service.getAppUser(session))
        }
        with(ExpiredGmailFixture()) {
            session.setAttribute(
                OAuthBffService.SESSION_APP_USER,
                AppUserSession(
                    userId = USER_ID,
                    providerId = "google",
                    encryptedRefreshToken = crypto.encrypt("app-refresh"),
                    tokenExpiresAt = System.currentTimeMillis() - 1000L
                )
            )
            http.nextPostResponse = rejected
            assertFalse(service.validateAndRefresh(session))
            assertTrue(session.isInvalid)
        }
    }

    companion object {
        private const val USER_ID = "keycloak:alice"
    }
}
