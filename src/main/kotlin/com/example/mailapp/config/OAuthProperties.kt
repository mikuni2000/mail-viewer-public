package com.example.mailapp.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * RFC 10017 (OAuth 2.0 for Browser-Based Applications) Full BFF 向けプロバイダー設定。
 * 例: oauth.providers.google.*
 */
@ConfigurationProperties(prefix = "oauth")
class OAuthProperties {
    var providers: MutableMap<String, ProviderConfig> = LinkedHashMap()

    fun enabledProviders(): Map<String, ProviderConfig> =
        providers.filterValues { it.isConfigured() }

    class ProviderConfig {
        var enabled: Boolean = true
        var role: String = "MAIL"
        var displayName: String = ""
        var authorizationUri: String = ""
        var tokenUri: String = ""
        var userInfoUri: String = ""
        var revocationUri: String = ""
        var jwksUri: String = ""
        var endSessionUri: String = ""
        var issuer: String = ""
        var clientId: String = ""
        var clientSecret: String = ""
        var scopes: String = ""
        var redirectUri: String = ""
        var imapHost: String = ""
        var imapPort: Int = 993
        /** 受信サーバーが Authentication-Results に記載する authserv-id（IMAP ホストのドメインと異なる場合に指定） */
        var imapAuthservId: String = ""
        var smtpHost: String = ""
        var smtpPort: Int = 465
        var authMethod: String = "XOAUTH2"
        var accessType: String = ""
        var prompt: String = ""

        fun isAppLogin(): Boolean = role.equals("APP_LOGIN", ignoreCase = true)

        fun isConfigured(): Boolean =
            enabled &&
                clientId.isNotBlank() &&
                clientSecret.isNotBlank() &&
                authorizationUri.isNotBlank() &&
                tokenUri.isNotBlank()
    }
}
