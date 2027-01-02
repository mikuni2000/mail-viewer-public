package com.example.mailapp.service

import com.example.mailapp.config.OAuthProperties
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.ECDSASigner
import com.nimbusds.jose.jwk.Curve
import com.nimbusds.jose.jwk.ECKey
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.ECKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.JwtException
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Base64
import java.util.Date

internal class OAuthJwtVerifierTest {

    private class RoutingFakeHttpExchange(
        private val responses: Map<String, String>
    ) : OAuthBffService.OAuthHttpExchange {
        override fun postForm(url: String, formParams: Map<String, String>): OAuthBffService.HttpResponseData =
            OAuthBffService.HttpResponseData(404, "{}")

        override fun getJson(url: String, bearerToken: String): OAuthBffService.HttpResponseData {
            val body = responses[url] ?: return OAuthBffService.HttpResponseData(404, "{}")
            return OAuthBffService.HttpResponseData(200, body)
        }
    }

    private fun generateEcKey(kid: String): ECKey =
        ECKeyGenerator(Curve.P_256)
            .keyID(kid)
            .generate()

    private fun signEs256(key: ECKey, claims: JWTClaimsSet): String {
        val header = JWSHeader.Builder(JWSAlgorithm.ES256).keyID(key.keyID).build()
        val jwt = SignedJWT(header, claims)
        jwt.sign(ECDSASigner(key))
        return jwt.serialize()
    }

    private fun jwksJson(key: ECKey): String = JWKSet(key.toPublicJWK()).toString()

    private fun providerConfig(
        issuer: String = "https://idp.example.com",
        jwksUri: String = "https://idp.example.com/jwks",
        clientId: String = "mail-viewer-client"
    ) = OAuthProperties.ProviderConfig().apply {
        this.issuer = issuer
        this.jwksUri = jwksUri
        this.clientId = clientId
    }

    @Test
    @DisplayName("ES256 署名済み Back-Channel Logout JWT を検証でき、改ざん署名は拒否される")
    fun backChannelLogoutSupportsEs256AndRejectsTamperedSignature() {
        val ecKey = generateEcKey("ec-kid-1")
        val http = RoutingFakeHttpExchange(mapOf("https://idp.example.com/jwks" to jwksJson(ecKey)))
        val verifier = OAuthJwtVerifier(http, JsonMapper.builder().findAndAddModules().build())
        val cfg = providerConfig()

        val validToken = signEs256(
            ecKey,
            JWTClaimsSet.Builder()
                .issuer("https://idp.example.com")
                .audience("mail-viewer-client")
                .subject("user-ec-1")
                .claim("sid", "sid-ec-1")
                .expirationTime(Date.from(Instant.now().plusSeconds(120)))
                .claim("events", mapOf("http://schemas.openid.net/event/backchannel-logout" to emptyMap<String, Any>()))
                .build()
        )
        val verified = verifier.verifyBackChannelLogoutToken("ec-idp", cfg, validToken)
        assertNotNull(verified)
        assertEquals("user-ec-1", verified!!.sub)
        assertEquals("sid-ec-1", verified.sid)

        val parts = validToken.split(".")
        val tamperedSig = parts[2].reversed()
        val tampered = "${parts[0]}.${parts[1]}.$tamperedSig"
        assertNull(verifier.verifyBackChannelLogoutToken("ec-idp", cfg, tampered))
    }

    @Test
    @DisplayName("jwksUri 未指定でも issuer から OIDC Discovery (/.well-known/openid-configuration) で解決し ES256 検証できる")
    fun resolvesJwksUriViaOidcDiscovery() {
        val ecKey = generateEcKey("disc-kid-1")
        val http = RoutingFakeHttpExchange(
            mapOf(
                "https://idp.example.com/.well-known/openid-configuration" to """{"jwks_uri":"https://idp.example.com/oauth/certs"}""",
                "https://idp.example.com/oauth/certs" to jwksJson(ecKey)
            )
        )
        val verifier = OAuthJwtVerifier(http, JsonMapper.builder().findAndAddModules().build())
        val cfg = providerConfig(issuer = "https://idp.example.com/", jwksUri = "")

        val token = signEs256(
            ecKey,
            JWTClaimsSet.Builder()
                .issuer("https://idp.example.com/")
                .audience("mail-viewer-client")
                .subject("disc-sub")
                .issueTime(Date.from(Instant.now()))
                .claim("events", mapOf("http://schemas.openid.net/event/backchannel-logout" to emptyMap<String, Any>()))
                .build()
        )
        val claims = verifier.verifyBackChannelLogoutToken("disc-idp", cfg, token)
        assertNotNull(claims)
        assertEquals("disc-sub", claims!!.sub)
        assertNull(claims.sid)
    }

    @Test
    @DisplayName("verifyIdTokenOrDecode は ES256 検証成功し、不正署名・期限切れ・alg:none を拒否する")
    fun verifyIdTokenValidatesSignatureAndClaims() {
        val ecKey = generateEcKey("id-kid-1")
        val wrongKey = generateEcKey("id-kid-1")
        val http = RoutingFakeHttpExchange(mapOf("https://idp.example.com/jwks" to jwksJson(ecKey)))
        val verifier = OAuthJwtVerifier(http, JsonMapper.builder().findAndAddModules().build())
        val cfg = providerConfig()

        val validIdToken = signEs256(
            ecKey,
            JWTClaimsSet.Builder()
                .issuer("https://idp.example.com")
                .audience("mail-viewer-client")
                .subject("alice")
                .claim("email", "alice@example.com")
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build()
        )
        val claims = verifier.verifyIdTokenOrDecode("ec-idp", cfg, validIdToken)
        assertEquals("alice", claims["sub"])
        assertEquals("alice@example.com", claims["email"])

        val badSigToken = signEs256(
            wrongKey,
            JWTClaimsSet.Builder()
                .issuer("https://idp.example.com")
                .audience("mail-viewer-client")
                .subject("alice")
                .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .build()
        )
        assertThrows(JwtException::class.java) {
            verifier.verifyIdTokenOrDecode("ec-idp", cfg, badSigToken)
        }

        val expiredToken = signEs256(
            ecKey,
            JWTClaimsSet.Builder()
                .issuer("https://idp.example.com")
                .audience("mail-viewer-client")
                .subject("alice")
                .expirationTime(Date.from(Instant.now().minusSeconds(120)))
                .build()
        )
        assertThrows(JwtException::class.java) {
            verifier.verifyIdTokenOrDecode("ec-idp", cfg, expiredToken)
        }

        val h = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"alg":"none"}""".toByteArray(StandardCharsets.UTF_8))
        val p = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"alice"}""".toByteArray(StandardCharsets.UTF_8))
        assertThrows(JwtException::class.java) {
            verifier.verifyIdTokenOrDecode("ec-idp", cfg, "$h.$p.")
        }
    }

    @Test
    @DisplayName("Back-Channel Logout は nonce 含有・events 欠落・sub/sid 両欠落を拒否し、exp なし+有効 iat を受理する")
    fun backChannelLogoutValidatesRequiredLogoutClaims() {
        val ecKey = generateEcKey("claim-kid-1")
        val http = RoutingFakeHttpExchange(mapOf("https://idp.example.com/jwks" to jwksJson(ecKey)))
        val verifier = OAuthJwtVerifier(http, JsonMapper.builder().findAndAddModules().build())
        val cfg = providerConfig()
        val events = mapOf("http://schemas.openid.net/event/backchannel-logout" to emptyMap<String, Any>())

        // nonce 含有は拒否
        val withNonce = signEs256(
            ecKey,
            JWTClaimsSet.Builder()
                .issuer("https://idp.example.com")
                .audience("mail-viewer-client")
                .subject("s1")
                .claim("nonce", "forbidden")
                .expirationTime(Date.from(Instant.now().plusSeconds(120)))
                .claim("events", events)
                .build()
        )
        assertNull(verifier.verifyBackChannelLogoutToken("ec-idp", cfg, withNonce))

        // events 欠落は拒否
        val noEvents = signEs256(
            ecKey,
            JWTClaimsSet.Builder()
                .issuer("https://idp.example.com")
                .audience("mail-viewer-client")
                .subject("s1")
                .expirationTime(Date.from(Instant.now().plusSeconds(120)))
                .build()
        )
        assertNull(verifier.verifyBackChannelLogoutToken("ec-idp", cfg, noEvents))

        // sub/sid 両欠落は拒否
        val noSubOrSid = signEs256(
            ecKey,
            JWTClaimsSet.Builder()
                .issuer("https://idp.example.com")
                .audience("mail-viewer-client")
                .expirationTime(Date.from(Instant.now().plusSeconds(120)))
                .claim("events", events)
                .build()
        )
        assertNull(verifier.verifyBackChannelLogoutToken("ec-idp", cfg, noSubOrSid))

        // exp なし + 有効 iat は受理
        val iatOnly = signEs256(
            ecKey,
            JWTClaimsSet.Builder()
                .issuer("https://idp.example.com")
                .audience("mail-viewer-client")
                .claim("sid", "sid-only")
                .issueTime(Date.from(Instant.now().minusSeconds(10)))
                .claim("events", events)
                .build()
        )
        val ok = verifier.verifyBackChannelLogoutToken("ec-idp", cfg, iatOnly)
        assertNotNull(ok)
        assertNull(ok!!.sub)
        assertEquals("sid-only", ok.sid)
    }
}
