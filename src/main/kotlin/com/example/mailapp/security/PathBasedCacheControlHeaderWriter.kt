package com.example.mailapp.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.security.web.header.HeaderWriter

/**
 * パス別に適切な Cache-Control ヘッダーを付与する Spring Security HeaderWriter。
 * - `/api/` 配下: 認証・メール内容の共有キャッシュ/ブラウザキャッシュ残留防止のため `no-store`
 * - PWA エントリポイント（HTML / sw.js / manifest）: 更新即時反映のため `no-cache`
 * - ハッシュ付き静的アセット（`assets` 配下等）: 未指定（ブラウザキャッシュ維持）
 * コントローラ等で既に Cache-Control が設定されている場合（SSE の `no-cache, no-transform` 等）は上書きしない。
 */
class PathBasedCacheControlHeaderWriter : HeaderWriter {

    override fun writeHeaders(request: HttpServletRequest, response: HttpServletResponse) {
        if (response.containsHeader(HttpHeaders.CACHE_CONTROL)) {
            return
        }
        val uri = request.requestURI ?: return
        when {
            uri.startsWith("/api/") ->
                response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store")
            uri == "/sw.js" ||
                uri == "/manifest.webmanifest" ||
                uri == "/" ||
                uri == "/mobile" ||
                uri == "/mobile/" ||
                uri.endsWith(".html") ->
                response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache")
        }
    }
}
