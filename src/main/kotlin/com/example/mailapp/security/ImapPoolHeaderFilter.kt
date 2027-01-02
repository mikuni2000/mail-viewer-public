package com.example.mailapp.security

import com.example.mailapp.service.ImapPoolMetricsContext
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * 各 HTTP リクエストの開始時に [ImapPoolMetricsContext] を初期化し、
 * IMAP プール利用時の `X-Imap-Pool` レスポンスヘッダー出力を保証するフィルター。
 */
@Component
class ImapPoolHeaderFilter : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        ImapPoolMetricsContext.start(response)
        try {
            filterChain.doFilter(request, response)
        } finally {
            ImapPoolMetricsContext.clear()
        }
    }
}
