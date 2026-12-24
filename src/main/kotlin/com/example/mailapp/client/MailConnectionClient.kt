package com.example.mailapp.client

/**
 * メールサーバーへの接続・認証検証インターフェース。
 */
interface MailConnectionClient {

    /**
     * メールサーバーへの接続・認証テスト
     */
    @Throws(MailClientException::class)
    fun testConnection(credentials: MailCredentials): Boolean
}
