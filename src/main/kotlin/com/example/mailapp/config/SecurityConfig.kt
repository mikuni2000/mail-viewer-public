package com.example.mailapp.config

import com.example.mailapp.dto.ApiErrorResponse
import com.example.mailapp.security.AllowedOrigins
import com.example.mailapp.security.LoginRateLimiter
import com.example.mailapp.security.PathBasedCacheControlHeaderWriter
import com.example.mailapp.security.SameOriginRequestFilter
import com.example.mailapp.security.SessionAccountResolver
import com.example.mailapp.security.SessionAuthenticationFilter
import com.example.mailapp.service.OAuthBffService
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import jakarta.servlet.DispatcherType
import jakarta.servlet.http.HttpServletResponse
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.access.intercept.AuthorizationFilter
import org.springframework.security.web.context.NullSecurityContextRepository
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import org.springframework.web.filter.CorsFilter
import java.time.Duration

/**
 * Spring Security 設定（Deny-by-Default 認可・CORS・Origin 検証・セキュリティヘッダー統合）。
 * 復号済みパスワードを含む認証情報は HttpSession/Redis へ保存しないため [NullSecurityContextRepository] を使用する。
 */
@Configuration
@EnableWebSecurity
class SecurityConfig {

    @Bean
    fun loginRateLimiter(
        @Value("\${app.security.login.max-failures-per-account:5}") maxPerAccount: Int,
        @Value("\${app.security.login.max-failures-per-ip:20}") maxPerIp: Int,
        @Value("\${app.security.login.window:15m}") window: Duration
    ): LoginRateLimiter = LoginRateLimiter(maxPerAccount, maxPerIp, window)

    @Bean
    fun allowedOrigins(
        @Value("\${cors.allowed-origin-patterns:http://localhost:5173,http://localhost:3000,http://localhost:8080,capacitor://localhost,ionic://localhost}")
        patterns: String
    ): AllowedOrigins = AllowedOrigins(patterns)

    @Bean
    fun corsConfigurationSource(allowedOrigins: AllowedOrigins): CorsConfigurationSource {
        val config = object : CorsConfiguration() {
            override fun checkOrigin(requestOrigin: String?): String? =
                requestOrigin?.takeIf { allowedOrigins.matches(it) }
        }.apply {
            allowedMethods = listOf("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
            allowedHeaders = listOf("*")
            allowCredentials = true
            maxAge = 3600L
        }
        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/api/**", config)
        }
    }

    @Bean
    fun securityFilterChain(
        http: HttpSecurity,
        corsConfigurationSource: CorsConfigurationSource,
        accountResolverProvider: ObjectProvider<SessionAccountResolver>,
        oauthBffServiceProvider: ObjectProvider<OAuthBffService>,
        objectMapperProvider: ObjectProvider<ObjectMapper>,
        @Value("\${app.security.origin-check.enabled:true}") originCheckEnabled: Boolean,
        allowedOrigins: AllowedOrigins,
        @Value("\${springdoc.api-docs.enabled:false}") apiDocsEnabled: Boolean,
        @Value("\${springdoc.swagger-ui.enabled:false}") swaggerUiEnabled: Boolean
    ): SecurityFilterChain {
        val objectMapper = objectMapperProvider.getIfAvailable { JsonMapper.builder().findAndAddModules().build() }
        val sameOriginFilter = SameOriginRequestFilter(originCheckEnabled, allowedOrigins)
        val sessionAuthFilter = SessionAuthenticationFilter(accountResolverProvider, oauthBffServiceProvider)

        http
            .csrf { it.disable() }
            .cors { it.configurationSource(corsConfigurationSource) }
            .httpBasic { it.disable() }
            .formLogin { it.disable() }
            .logout { it.disable() }
            .securityContext { it.securityContextRepository(NullSecurityContextRepository()) }
            .headers { headers ->
                headers.contentTypeOptions {}
                headers.frameOptions { it.deny() }
                headers.referrerPolicy {
                    it.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)
                }
                headers.permissionsPolicyHeader {
                    it.policy("camera=(), microphone=(), geolocation=()")
                }
                headers.httpStrictTransportSecurity {
                    it.maxAgeInSeconds(31536000)
                    it.includeSubDomains(false)
                }
                headers.cacheControl { it.disable() }
                headers.addHeaderWriter(PathBasedCacheControlHeaderWriter())
            }
            .addFilterBefore(sameOriginFilter, CorsFilter::class.java)
            .addFilterBefore(sessionAuthFilter, AuthorizationFilter::class.java)
            .exceptionHandling { ex ->
                ex.authenticationEntryPoint { _, response, _ ->
                    writeJsonError(response, HttpServletResponse.SC_UNAUTHORIZED, "ログインが必要です", objectMapper)
                }
                ex.accessDeniedHandler { request, response, _ ->
                    val auth = SecurityContextHolder.getContext().authentication
                    val hasMailUser = auth?.authorities?.any { it.authority == "ROLE_MAIL_USER" } == true
                    val isApi = request.requestURI?.startsWith("/api/") == true
                    if (!hasMailUser && isApi) {
                        writeJsonError(response, HttpServletResponse.SC_UNAUTHORIZED, "ログインが必要です", objectMapper)
                    } else {
                        writeJsonError(response, HttpServletResponse.SC_FORBIDDEN, "アクセス権限がありません", objectMapper)
                    }
                }
            }
            .authorizeHttpRequests { auth ->
                auth.dispatcherTypeMatchers(DispatcherType.ASYNC, DispatcherType.FORWARD, DispatcherType.ERROR).permitAll()
                auth.requestMatchers(HttpMethod.OPTIONS, "/api/**").permitAll()
                if (apiDocsEnabled) {
                    auth.requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/**").permitAll()
                }
                if (swaggerUiEnabled) {
                    auth.requestMatchers(HttpMethod.GET, "/swagger-ui.html", "/swagger-ui/**").permitAll()
                }
                auth.requestMatchers(HttpMethod.GET, "/api/status", "/api/oauth2/authorize/**", "/api/oauth2/callback/**").permitAll()
                auth.requestMatchers(HttpMethod.POST, "/api/login", "/api/logout", "/api/oauth2/backchannel-logout/**").permitAll()
                auth.requestMatchers(HttpMethod.GET, "/api/login-history", "/api/debug/info").hasAnyRole("MAIL_USER", "APP_USER")
                auth.requestMatchers("/api/**").hasRole("MAIL_USER")
                auth.requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                auth.requestMatchers("/actuator/**").denyAll()
                auth.requestMatchers(
                    HttpMethod.GET,
                    "/",
                    "/index.html",
                    "/mobile",
                    "/mobile/",
                    "/mobile/index.html",
                    "/favicon.ico",
                    "/manifest.webmanifest",
                    "/sw.js",
                    "/icons/**",
                    "/assets/**"
                ).permitAll()
                auth.requestMatchers(
                    HttpMethod.HEAD,
                    "/",
                    "/index.html",
                    "/mobile",
                    "/mobile/",
                    "/mobile/index.html",
                    "/favicon.ico",
                    "/manifest.webmanifest",
                    "/sw.js",
                    "/icons/**",
                    "/assets/**"
                ).permitAll()
                auth.anyRequest().authenticated()
            }

        return http.build()
    }

    private fun writeJsonError(
        response: HttpServletResponse,
        status: Int,
        message: String,
        objectMapper: ObjectMapper
    ) {
        response.status = status
        response.contentType = "application/json;charset=UTF-8"
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store")
        response.outputStream.write(objectMapper.writeValueAsBytes(ApiErrorResponse(message)))
    }
}
