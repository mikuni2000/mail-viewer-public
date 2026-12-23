package com.example.mailapp.service

import com.example.mailapp.config.OAuthProperties
import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * JWKS 取得・キャッシュ、RSA JWT 署名検証、Back-Channel Logout トークン検証を担当するサポートクラス。
 */
internal class OAuthJwtVerifier(
    private val httpExchange: OAuthBffService.OAuthHttpExchange,
    private val objectMapper: ObjectMapper
) {

    data class BackChannelLogoutClaims(val sub: String?, val sid: String?)

    private data class CachedJwks(val keys: List<Map<String, Any?>>, val fetchedAt: Long)

    private val jwksCache = ConcurrentHashMap<String, CachedJwks>()

    fun verifyBackChannelLogoutToken(
        providerId: String,
        cfg: OAuthProperties.ProviderConfig,
        logoutToken: String
    ): BackChannelLogoutClaims? {
        if (cfg.jwksUri.isBlank()) {
            log.warn("Back-channel logout rejected: jwksUri not configured for provider={}", providerId)
            return null
        }
        return try {
            val parts = logoutToken.trim().split(".")
            if (parts.size != 3) return null

            val headerJson = String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8)
            val payloadJson = String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
            val header = parseJsonMap(headerJson)
            val claims = parseJsonMap(payloadJson)

            val alg = header["alg"]?.toString() ?: return null
            val jcaAlg = when (alg) {
                "RS256" -> "SHA256withRSA"
                "RS384" -> "SHA384withRSA"
                "RS512" -> "SHA512withRSA"
                else -> {
                    log.warn("Unsupported logout_token alg={} for provider={}", alg, providerId)
                    return null
                }
            }
            val kid = header["kid"]?.toString()
            val signedBytes = "${parts[0]}.${parts[1]}".toByteArray(StandardCharsets.US_ASCII)
            val sigBytes = Base64.getUrlDecoder().decode(parts[2])
            if (!verifyRsaSignature(providerId, cfg.jwksUri, kid, jcaAlg, signedBytes, sigBytes)) {
                log.warn("Back-channel logout rejected: invalid JWT signature (provider={})", providerId)
                return null
            }

            val claimIss = claims["iss"]?.toString()?.trim()
            val expectedIss = cfg.issuer.trim()
            if (claimIss.isNullOrEmpty() || (expectedIss.isNotEmpty() && claimIss != expectedIss)) {
                log.warn("Back-channel logout rejected: iss mismatch (provider={}, iss={})", providerId, claimIss)
                return null
            }
            if (!isValidAud(claims["aud"], cfg.clientId)) {
                log.warn("Back-channel logout rejected: aud mismatch (provider={})", providerId)
                return null
            }
            if (claims.containsKey("nonce")) {
                log.warn("Back-channel logout rejected: nonce must not be present (provider={})", providerId)
                return null
            }
            val events = claims["events"] as? Map<*, *>
            if (events == null || !events.containsKey(BACKCHANNEL_LOGOUT_EVENT)) {
                log.warn("Back-channel logout rejected: missing backchannel-logout event (provider={})", providerId)
                return null
            }
            val now = System.currentTimeMillis()
            val exp = (claims["exp"] as? Number)?.toLong()
            val iat = (claims["iat"] as? Number)?.toLong()
            if (exp != null) {
                if ((exp * 1000L) + 30_000L < now) {
                    log.warn("Back-channel logout rejected: expired logout_token (provider={})", providerId)
                    return null
                }
            } else if (iat != null) {
                val iatMs = iat * 1000L
                if (iatMs < now - 300_000L || iatMs > now + 30_000L) {
                    log.warn("Back-channel logout rejected: iat out of acceptable window (provider={})", providerId)
                    return null
                }
            } else {
                log.warn("Back-channel logout rejected: neither exp nor iat present (provider={})", providerId)
                return null
            }
            val sub = claims["sub"]?.toString()?.takeIf { it.isNotBlank() }
            val sid = claims["sid"]?.toString()?.takeIf { it.isNotBlank() }
            if (sub == null && sid == null) {
                log.warn("Back-channel logout rejected: neither sub nor sid present (provider={})", providerId)
                return null
            }

            BackChannelLogoutClaims(sub, sid)
        } catch (e: Exception) {
            log.warn("Back-channel logout processing failed: provider={}, error={}", providerId, e.message)
            null
        }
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

    private fun verifyRsaSignature(
        providerId: String,
        jwksUri: String,
        kid: String?,
        jcaAlg: String,
        signedBytes: ByteArray,
        sigBytes: ByteArray
    ): Boolean {
        val cachedKey = resolveRsaPublicKey(providerId, jwksUri, kid, forceRefresh = false)
        if (cachedKey != null && verifyWithKey(cachedKey, jcaAlg, signedBytes, sigBytes)) {
            return true
        }
        val refreshedKey = resolveRsaPublicKey(providerId, jwksUri, kid, forceRefresh = true) ?: return false
        return verifyWithKey(refreshedKey, jcaAlg, signedBytes, sigBytes)
    }

    private fun verifyWithKey(
        publicKey: PublicKey,
        jcaAlg: String,
        signedBytes: ByteArray,
        sigBytes: ByteArray
    ): Boolean = try {
        val sig = Signature.getInstance(jcaAlg)
        sig.initVerify(publicKey)
        sig.update(signedBytes)
        sig.verify(sigBytes)
    } catch (e: Exception) {
        false
    }

    private fun resolveRsaPublicKey(
        providerId: String,
        jwksUri: String,
        kid: String?,
        forceRefresh: Boolean
    ): PublicKey? {
        val now = System.currentTimeMillis()
        val cached = jwksCache[providerId]
        var keys = if (!forceRefresh && cached != null && (now - cached.fetchedAt) < JWKS_CACHE_TTL_MS) {
            cached.keys
        } else {
            null
        }
        var jwk = findMatchingRsaJwk(keys, kid)
        if (jwk == null) {
            val resp = httpExchange.getJson(jwksUri, "")
            if (resp.statusCode !in 200..299) return null
            val jwksMap = parseJsonMap(resp.body)
            @Suppress("UNCHECKED_CAST")
            keys = (jwksMap["keys"] as? List<Map<String, Any?>>) ?: emptyList()
            jwksCache[providerId] = CachedJwks(keys, now)
            jwk = findMatchingRsaJwk(keys, kid)
        }
        val target = jwk ?: return null
        val nStr = target["n"]?.toString() ?: return null
        val eStr = target["e"]?.toString() ?: return null
        val n = BigInteger(1, Base64.getUrlDecoder().decode(nStr))
        val e = BigInteger(1, Base64.getUrlDecoder().decode(eStr))
        return KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e))
    }

    private fun findMatchingRsaJwk(keys: List<Map<String, Any?>>?, kid: String?): Map<String, Any?>? {
        if (keys.isNullOrEmpty()) return null
        val rsaKeys = keys.filter { "RSA".equals(it["kty"]?.toString(), ignoreCase = true) }
        if (!kid.isNullOrBlank()) {
            return rsaKeys.firstOrNull { kid == it["kid"]?.toString() }
        }
        return rsaKeys.firstOrNull()
    }

    private fun isValidAud(aud: Any?, expectedClientId: String): Boolean =
        when (aud) {
            is String -> aud == expectedClientId
            is Collection<*> -> aud.any { it?.toString() == expectedClientId }
            else -> false
        }

    companion object {
        private val log = LoggerFactory.getLogger(OAuthJwtVerifier::class.java)
        private const val BACKCHANNEL_LOGOUT_EVENT = "http://schemas.openid.net/event/backchannel-logout"
        private const val JWKS_CACHE_TTL_MS = 3_600_000L
    }
}
