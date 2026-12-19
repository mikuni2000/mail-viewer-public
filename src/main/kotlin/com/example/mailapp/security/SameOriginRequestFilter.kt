package com.example.mailapp.security

import jakarta.servlet.FilterChain
import jakarta.servlet.ServletException
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.io.IOException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

/**
 * CSRF 対策（多層防御）: 状態変更系 API (POST/PUT/PATCH/DELETE) で Origin ヘッダーが付与されている場合、
 * 同一オリジンまたは許可済みオリジン (cors.allowed-origin-patterns) 以外からのリクエストを 403 で拒否する。
 * Origin が無いリクエスト（非ブラウザクライアント等）は対象外。セッション Cookie の SameSite 属性と併用する。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
class SameOriginRequestFilter(
    @Value("\${app.security.origin-check.enabled:true}")
    private val enabled: Boolean,
    @Value("\${cors.allowed-origin-patterns:http://localhost:3000,http://localhost:8080,capacitor://localhost,ionic://localhost}")
    allowedOriginPatterns: String
) : OncePerRequestFilter() {

    private val allowedOrigins: List<Pattern> = allowedOriginPatterns
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { globToPattern(it) }

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        if (!enabled) return true
        val uri = request.requestURI
        return uri == null || !uri.startsWith("/api/") || request.method !in UNSAFE_METHODS
    }

    @Throws(ServletException::class, IOException::class)
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain
    ) {
        val origin = request.getHeader("Origin")
        if (origin == null || isAllowed(origin, request)) {
            chain.doFilter(request, response)
            return
        }
        log.warn("Rejected cross-origin {} {} from origin [{}]", request.method, request.requestURI, origin)
        response.status = HttpServletResponse.SC_FORBIDDEN
        response.contentType = "application/json;charset=UTF-8"
        response.outputStream.write("{\"error\":\"許可されていないオリジンからのリクエストです\"}".toByteArray(StandardCharsets.UTF_8))
    }

    internal fun isAllowed(origin: String, request: HttpServletRequest): Boolean {
        for (p in allowedOrigins) {
            if (p.matcher(origin).matches()) return true
        }
        return try {
            val uri = URI.create(origin)
            val uriHost = uri.host ?: return false // "null" オリジン等
            val host = request.getHeader("Host") ?: return false
            val originAuthority = if (uri.port >= 0) "$uriHost:${uri.port}" else uriHost
            originAuthority.equals(host, ignoreCase = true) ||
                (uri.port < 0 && isDefaultPortMatch(uri.scheme, uriHost, host))
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(SameOriginRequestFilter::class.java)
        private val UNSAFE_METHODS = setOf("POST", "PUT", "PATCH", "DELETE")

        private fun globToPattern(glob: String): Pattern {
            val regex = glob.split("*").joinToString(".*") { Pattern.quote(it) }
            return Pattern.compile(regex, Pattern.CASE_INSENSITIVE)
        }

        private fun isDefaultPortMatch(scheme: String?, originHost: String, hostHeader: String): Boolean {
            val defaultPort = when {
                "https".equals(scheme, ignoreCase = true) -> "443"
                "http".equals(scheme, ignoreCase = true) -> "80"
                else -> null
            }
            return defaultPort != null && hostHeader.equals("$originHost:$defaultPort", ignoreCase = true)
        }
    }
}
