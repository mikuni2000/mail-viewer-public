package com.example.mailapp.security

import com.example.mailapp.controller.ServiceUnavailableException
import com.example.mailapp.service.OAuthBffService
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.ObjectProvider
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

/**
 * HttpSession 内のメールアカウント / OIDC アプリユーザー情報を検証し、
 * リクエスト単位で Spring Security の SecurityContext へ認証情報と権限（ROLE_MAIL_USER / ROLE_APP_USER）を設定するフィルタ。
 * Servlet コンテナ自動登録による二重実行を防ぐため @Component は付与せず、SecurityConfig から SecurityFilterChain にのみ登録する。
 */
class SessionAuthenticationFilter(
    private val accountResolverProvider: ObjectProvider<SessionAccountResolver>,
    private val oauthBffServiceProvider: ObjectProvider<OAuthBffService>
) : OncePerRequestFilter() {

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        val uri = request.requestURI ?: return true
        if (!uri.startsWith("/api/")) return true
        if ("OPTIONS".equals(request.method, ignoreCase = true)) return true
        return uri == "/api/status" ||
            uri == "/api/login" ||
            uri == "/api/logout" ||
            uri.startsWith("/api/oauth2/")
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        val session = request.getSession(false)
        if (session == null) {
            filterChain.doFilter(request, response)
            return
        }

        val oauthBff = oauthBffServiceProvider.ifAvailable
        if (oauthBff != null && !oauthBff.validateAndRefresh(session)) {
            filterChain.doFilter(request, response)
            return
        }

        val appUser = oauthBff?.getAppUser(session)
        var mailAccountUnavailable: ServiceUnavailableException? = null
        val mailAccount = try {
            accountResolverProvider.ifAvailable?.resolveAuthenticatedAccount(
                request = request,
                session = session,
                validateAppSession = false
            )
        } catch (e: ServiceUnavailableException) {
            // ここで失敗させると、アカウントの切り替えや削除もできなくなる。
            // メールアカウントを実際に使う API だけが CurrentMailAccountArgumentResolver で 503 になる
            mailAccountUnavailable = e
            null
        }

        val authorities = mutableListOf<SimpleGrantedAuthority>()
        if (mailAccount != null || mailAccountUnavailable != null) {
            authorities.add(SimpleGrantedAuthority("ROLE_MAIL_USER"))
        }
        if (appUser != null) {
            authorities.add(SimpleGrantedAuthority("ROLE_APP_USER"))
        }

        if (authorities.isNotEmpty()) {
            val principal = MailViewerPrincipal(mailAccount, appUser, mailAccountUnavailable)
            val auth = UsernamePasswordAuthenticationToken(principal, null, authorities)
            val context = SecurityContextHolder.createEmptyContext()
            context.authentication = auth
            SecurityContextHolder.setContext(context)
        }

        filterChain.doFilter(request, response)
    }
}
