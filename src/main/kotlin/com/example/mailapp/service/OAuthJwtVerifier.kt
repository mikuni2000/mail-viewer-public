package com.example.mailapp.service

import com.example.mailapp.config.OAuthProperties
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.client.ClientHttpRequest
import org.springframework.http.client.ClientHttpRequestFactory
import org.springframework.http.client.ClientHttpResponse
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.security.oauth2.jwt.JwtValidationException
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.web.client.RestTemplate
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * Spring Security [NimbusJwtDecoder] ベースの JWKS 取得・OIDC Discovery・
 * ID トークン / Back-Channel Logout トークン署名検証（RS/ES/PS 対応）コンポーネント。
 */
internal class OAuthJwtVerifier(
    private val httpExchange: OAuthBffService.OAuthHttpExchange,
    private val objectMapper: ObjectMapper
) {

    data class BackChannelLogoutClaims(val sub: String?, val sid: String?)

    private data class CachedDiscoveryJwksUri(val jwksUri: String, val fetchedAtMs: Long)

    private data class DecoderCacheKey(val providerId: String, val purpose: String)

    private data class CachedDecoder(val jwksUri: String, val decoder: NimbusJwtDecoder)

    private val discoveryCache = ConcurrentHashMap<String, CachedDiscoveryJwksUri>()
    private val decoderCache = ConcurrentHashMap<DecoderCacheKey, CachedDecoder>()
    // NimbusJwtDecoder の JWKS 取得は RestOperations しか受け取らず、RestClient に置き換えられない
    @Suppress("DEPRECATION")
    private val restTemplate = RestTemplate(OAuthHttpExchangeClientHttpRequestFactory(httpExchange))

    fun verifyBackChannelLogoutToken(
        providerId: String,
        cfg: OAuthProperties.ProviderConfig,
        logoutToken: String
    ): BackChannelLogoutClaims? {
        val trimmedToken = logoutToken.trim()
        if (trimmedToken.isEmpty()) return null

        val jwksUri = resolveJwksUri(providerId, cfg, forceRefresh = false)
        if (jwksUri.isNullOrBlank()) {
            log.warn("Back-channel logout rejected: jwksUri could not be resolved for provider={}", providerId)
            return null
        }

        return try {
            val jwt = decodeWithRotationRetry(
                providerId = providerId,
                purpose = PURPOSE_BACKCHANNEL_LOGOUT,
                cfg = cfg,
                initialJwksUri = jwksUri,
                token = trimmedToken,
                validator = buildBackChannelLogoutValidator(providerId, cfg)
            )
            val sub = jwt.subject?.takeIf { it.isNotBlank() }
            val sid = jwt.getClaimAsString("sid")?.takeIf { it.isNotBlank() }
            BackChannelLogoutClaims(sub, sid)
        } catch (e: JwtValidationException) {
            log.warn("Back-channel logout rejected: provider={}, errors={}", providerId, e.errors.map { it.description })
            null
        } catch (e: JwtException) {
            log.warn("Back-channel logout rejected: invalid JWT (provider={}, error={})", providerId, e.message)
            null
        } catch (e: Exception) {
            log.warn("Back-channel logout processing failed: provider={}, error={}", providerId, e.message)
            null
        }
    }

    /**
     * プロバイダーに `jwksUri` または `issuer` が設定されている場合は [NimbusJwtDecoder] で署名・クレーム検証を行い、
     * どちらも未設定の場合のみペイロードデコードへフォールバックする。
     */
    fun verifyIdTokenOrDecode(
        providerId: String,
        cfg: OAuthProperties.ProviderConfig,
        idToken: String
    ): Map<String, Any?> {
        val hasVerificationConfig = cfg.jwksUri.isNotBlank() || cfg.issuer.isNotBlank()
        if (!hasVerificationConfig) {
            return decodeJwtPayload(idToken)
        }
        val jwksUri = resolveJwksUri(providerId, cfg, forceRefresh = false)
            ?: throw BadJwtException("JWKS URI could not be resolved for provider=$providerId")
        val jwt = decodeWithRotationRetry(
            providerId = providerId,
            purpose = PURPOSE_ID_TOKEN,
            cfg = cfg,
            initialJwksUri = jwksUri,
            token = idToken.trim(),
            validator = buildIdTokenValidator(cfg)
        )
        return jwt.claims
    }

    fun parseJsonMap(json: String): Map<String, Any?> {
        if (json.isBlank()) return emptyMap()
        return objectMapper.readValue(json, object : TypeReference<Map<String, Any?>>() {})
    }

    fun decodeJwtPayload(jwt: String): Map<String, Any?> {
        val parts = jwt.split(".")
        if (parts.size < 2) {
            throw IllegalArgumentException("不正な ID トークン形式です")
        }
        val payloadBytes = Base64.getUrlDecoder().decode(parts[1])
        return parseJsonMap(String(payloadBytes, StandardCharsets.UTF_8))
    }

    private fun decodeWithRotationRetry(
        providerId: String,
        purpose: String,
        cfg: OAuthProperties.ProviderConfig,
        initialJwksUri: String,
        token: String,
        validator: OAuth2TokenValidator<Jwt>
    ): Jwt {
        val cacheKey = DecoderCacheKey(providerId, purpose)
        val decoder = getOrCreateDecoder(cacheKey, initialJwksUri, validator)
        return try {
            decoder.decode(token)
        } catch (e: JwtValidationException) {
            throw e
        } catch (e: JwtException) {
            // 同一 kid の鍵差し替えや JWKS URI 変更に対応するため、1 回のみキャッシュ破棄して再検証する
            decoderCache.remove(cacheKey)
            discoveryCache.remove(providerId)
            val refreshedJwksUri = resolveJwksUri(providerId, cfg, forceRefresh = true) ?: throw e
            val refreshedDecoder = getOrCreateDecoder(cacheKey, refreshedJwksUri, validator)
            refreshedDecoder.decode(token)
        }
    }

    private fun getOrCreateDecoder(
        cacheKey: DecoderCacheKey,
        jwksUri: String,
        validator: OAuth2TokenValidator<Jwt>
    ): NimbusJwtDecoder {
        val existing = decoderCache[cacheKey]
        if (existing != null && existing.jwksUri == jwksUri) {
            return existing.decoder
        }
        val created = NimbusJwtDecoder.withJwkSetUri(jwksUri)
            .jwsAlgorithms { algs ->
                SUPPORTED_ALGORITHMS.forEach { algs.add(it) }
            }
            .restOperations(restTemplate)
            .build()
        created.setJwtValidator(validator)
        decoderCache[cacheKey] = CachedDecoder(jwksUri, created)
        return created
    }

    private fun resolveJwksUri(
        providerId: String,
        cfg: OAuthProperties.ProviderConfig,
        forceRefresh: Boolean
    ): String? {
        val explicit = cfg.jwksUri.trim()
        if (explicit.isNotEmpty()) {
            return explicit
        }
        val issuer = cfg.issuer.trim().trimEnd('/')
        if (issuer.isEmpty()) {
            return null
        }

        val now = System.currentTimeMillis()
        val cached = discoveryCache[providerId]
        if (!forceRefresh && cached != null && (now - cached.fetchedAtMs) < DISCOVERY_CACHE_TTL_MS) {
            return cached.jwksUri
        }

        return try {
            val discoveryUrl = "$issuer/.well-known/openid-configuration"
            val resp = httpExchange.getJson(discoveryUrl, "")
            if (resp.statusCode !in 200..299) {
                log.warn("OIDC discovery failed: provider={}, status={}", providerId, resp.statusCode)
                return null
            }
            val metadata = parseJsonMap(resp.body)
            val discoveredJwksUri = metadata["jwks_uri"]?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: return null
            discoveryCache[providerId] = CachedDiscoveryJwksUri(discoveredJwksUri, now)
            discoveredJwksUri
        } catch (e: Exception) {
            log.warn("OIDC discovery error: provider={}, error={}", providerId, e.message)
            null
        }
    }

    private fun buildBackChannelLogoutValidator(
        providerId: String,
        cfg: OAuthProperties.ProviderConfig
    ): OAuth2TokenValidator<Jwt> {
        val expectedIss = cfg.issuer.trim()
        return OAuth2TokenValidator { jwt ->
            val claimIss = jwt.getClaimAsString("iss")?.trim()
            if (claimIss.isNullOrEmpty() || (expectedIss.isNotEmpty() && claimIss != expectedIss)) {
                return@OAuth2TokenValidator invalid("iss mismatch (provider=$providerId, iss=$claimIss)")
            }
            if (!isValidAud(jwt, cfg.clientId)) {
                return@OAuth2TokenValidator invalid("aud mismatch (provider=$providerId)")
            }
            if (jwt.hasClaim("nonce")) {
                return@OAuth2TokenValidator invalid("nonce must not be present (provider=$providerId)")
            }
            val events = jwt.claims["events"] as? Map<*, *>
            if (events == null || !events.containsKey(BACKCHANNEL_LOGOUT_EVENT)) {
                return@OAuth2TokenValidator invalid("missing backchannel-logout event (provider=$providerId)")
            }

            val now = Instant.now()
            val exp = jwt.expiresAt
            val iat = jwt.issuedAt
            if (exp != null) {
                if (!exp.plusSeconds(CLOCK_SKEW_SECONDS).isAfter(now)) {
                    return@OAuth2TokenValidator invalid("expired logout_token (provider=$providerId)")
                }
            } else if (iat != null) {
                if (iat.isBefore(now.minusSeconds(IAT_MAX_AGE_SECONDS)) || iat.isAfter(now.plusSeconds(CLOCK_SKEW_SECONDS))) {
                    return@OAuth2TokenValidator invalid("iat out of acceptable window (provider=$providerId)")
                }
            } else {
                return@OAuth2TokenValidator invalid("neither exp nor iat present (provider=$providerId)")
            }

            val sub = jwt.subject?.takeIf { it.isNotBlank() }
            val sid = jwt.getClaimAsString("sid")?.takeIf { it.isNotBlank() }
            if (sub == null && sid == null) {
                return@OAuth2TokenValidator invalid("neither sub nor sid present (provider=$providerId)")
            }

            OAuth2TokenValidatorResult.success()
        }
    }

    private fun buildIdTokenValidator(cfg: OAuthProperties.ProviderConfig): OAuth2TokenValidator<Jwt> {
        val expectedIss = cfg.issuer.trim()
        return OAuth2TokenValidator { jwt ->
            val claimIss = jwt.getClaimAsString("iss")?.trim()
            if (expectedIss.isNotEmpty() && claimIss != expectedIss) {
                return@OAuth2TokenValidator invalid("id_token iss mismatch: $claimIss")
            }
            if (!isValidAud(jwt, cfg.clientId)) {
                return@OAuth2TokenValidator invalid("id_token aud mismatch")
            }
            val exp = jwt.expiresAt
            if (exp == null || !exp.plusSeconds(CLOCK_SKEW_SECONDS).isAfter(Instant.now())) {
                return@OAuth2TokenValidator invalid("id_token expired or missing exp")
            }
            OAuth2TokenValidatorResult.success()
        }
    }

    private fun isValidAud(jwt: Jwt, expectedClientId: String): Boolean {
        val audience = jwt.audience ?: return false
        return audience.any { it == expectedClientId }
    }

    private fun invalid(description: String): OAuth2TokenValidatorResult =
        OAuth2TokenValidatorResult.failure(OAuth2Error("invalid_token", description, null))

    private class OAuthHttpExchangeClientHttpRequestFactory(
        private val httpExchange: OAuthBffService.OAuthHttpExchange
    ) : ClientHttpRequestFactory {
        override fun createRequest(uri: URI, httpMethod: HttpMethod): ClientHttpRequest =
            object : ClientHttpRequest {
                private val requestHeaders = HttpHeaders()
                private val requestBody = ByteArrayOutputStream()
                private val attributes = HashMap<String, Any>()

                override fun getMethod(): HttpMethod = httpMethod

                override fun getURI(): URI = uri

                override fun getHeaders(): HttpHeaders = requestHeaders

                override fun getAttributes(): MutableMap<String, Any> = attributes

                override fun getBody(): OutputStream = requestBody

                override fun execute(): ClientHttpResponse {
                    val resp = httpExchange.getJson(uri.toString(), "")
                    val bytes = resp.body.toByteArray(StandardCharsets.UTF_8)
                    val responseHeaders = HttpHeaders().apply {
                        contentType = MediaType.APPLICATION_JSON
                        contentLength = bytes.size.toLong()
                    }
                    return object : ClientHttpResponse {
                        override fun getStatusCode(): HttpStatusCode = HttpStatusCode.valueOf(resp.statusCode)
                        override fun getStatusText(): String = ""
                        override fun getHeaders(): HttpHeaders = responseHeaders
                        override fun getBody(): InputStream = ByteArrayInputStream(bytes)
                        override fun close() {}
                    }
                }
            }
    }

    companion object {
        private val log = LoggerFactory.getLogger(OAuthJwtVerifier::class.java)
        private const val BACKCHANNEL_LOGOUT_EVENT = "http://schemas.openid.net/event/backchannel-logout"
        private const val DISCOVERY_CACHE_TTL_MS = 3_600_000L
        private const val CLOCK_SKEW_SECONDS = 30L
        private const val IAT_MAX_AGE_SECONDS = 300L
        private const val PURPOSE_BACKCHANNEL_LOGOUT = "backchannel-logout"
        private const val PURPOSE_ID_TOKEN = "id-token"

        private val SUPPORTED_ALGORITHMS = listOf(
            SignatureAlgorithm.RS256,
            SignatureAlgorithm.RS384,
            SignatureAlgorithm.RS512,
            SignatureAlgorithm.ES256,
            SignatureAlgorithm.ES384,
            SignatureAlgorithm.ES512,
            SignatureAlgorithm.PS256,
            SignatureAlgorithm.PS384,
            SignatureAlgorithm.PS512
        )
    }
}
