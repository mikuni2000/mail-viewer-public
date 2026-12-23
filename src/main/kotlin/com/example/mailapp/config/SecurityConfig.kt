package com.example.mailapp.config

import com.example.mailapp.security.LoginRateLimiter
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration

/**
 * セキュリティ関連 Bean（ログイン試行制限）の設定。
 */
@Configuration
class SecurityConfig {

    @Bean
    fun loginRateLimiter(
        @Value("\${app.security.login.max-failures-per-account:5}") maxPerAccount: Int,
        @Value("\${app.security.login.max-failures-per-ip:20}") maxPerIp: Int,
        @Value("\${app.security.login.window:15m}") window: Duration
    ): LoginRateLimiter = LoginRateLimiter(maxPerAccount, maxPerIp, window)
}
