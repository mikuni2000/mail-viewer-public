package com.example.mailapp.security

import com.example.mailapp.controller.UnauthorizedException
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.ObjectProvider
import org.springframework.core.MethodParameter
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.bind.support.WebDataBinderFactory
import org.springframework.web.context.request.NativeWebRequest
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.method.support.ModelAndViewContainer

/**
 * [@CurrentMailAccount] が付与された [AuthenticatedAccount] 引数を解決する MVC 引数リゾルバ。
 * SecurityFilterChain 経由時は SecurityContext 内の [MailViewerPrincipal] を再利用し、
 * 未経由時（単体テスト等）は [SessionAccountResolver] へフォールバックする。
 */
@Component
class CurrentMailAccountArgumentResolver(
    private val accountResolverProvider: ObjectProvider<SessionAccountResolver>
) : HandlerMethodArgumentResolver {

    override fun supportsParameter(parameter: MethodParameter): Boolean =
        parameter.hasParameterAnnotation(CurrentMailAccount::class.java) &&
            AuthenticatedAccount::class.java.isAssignableFrom(parameter.parameterType)

    override fun resolveArgument(
        parameter: MethodParameter,
        mavContainer: ModelAndViewContainer?,
        webRequest: NativeWebRequest,
        binderFactory: WebDataBinderFactory?
    ): Any {
        val principal = SecurityContextHolder.getContext().authentication?.principal as? MailViewerPrincipal
        if (principal?.mailAccount != null) {
            return principal.mailAccount
        }
        principal?.mailAccountUnavailable?.let { throw it }

        val accountResolver = accountResolverProvider.ifAvailable
            ?: throw UnauthorizedException()
        val request = webRequest.getNativeRequest(HttpServletRequest::class.java)
        val session = request?.getSession(false)
        return accountResolver.resolveAuthenticatedAccount(request, session)
            ?: throw UnauthorizedException()
    }
}
