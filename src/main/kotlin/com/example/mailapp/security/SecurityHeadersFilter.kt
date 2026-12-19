package com.example.mailapp.security

import jakarta.servlet.FilterChain
import jakarta.servlet.ServletException
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.io.IOException

/**
 * 全レスポンスに基本的なセキュリティヘッダーを付与し、API レスポンスのキャッシュを禁止する。
 * <p>CSP は、メール本文の iframe(srcdoc) がページの CSP を継承して外部画像等の表示に影響するため、ここでは付与しない。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class SecurityHeadersFilter : OncePerRequestFilter() {

    @Throws(ServletException::class, IOException::class)
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain
    ) {
        response.setHeader("X-Content-Type-Options", "nosniff")
        response.setHeader("X-Frame-Options", "DENY")
        response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin")
        response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()")
        if (request.isSecure) {
            response.setHeader("Strict-Transport-Security", "max-age=31536000")
        }
        val uri = request.requestURI
        if (uri != null && uri.startsWith("/api/")) {
            // メール内容・認証情報を含み得る API レスポンスを共有キャッシュ/ブラウザキャッシュに残さない
            response.setHeader("Cache-Control", "no-store")
        } else if (
            uri == "/sw.js" ||
            uri == "/manifest.webmanifest" ||
            uri == "/" ||
            uri == "/mobile" ||
            uri == "/mobile/" ||
            uri?.endsWith(".html") == true
        ) {
            // Service Worker・マニフェスト・HTML エントリポイントは毎回再検証させ、PWA の更新が即時反映されるようにする
            response.setHeader("Cache-Control", "no-cache")
        }
        chain.doFilter(request, response)
    }
}
