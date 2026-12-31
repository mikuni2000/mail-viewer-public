package com.example.mailapp.client

import com.example.mailapp.dto.MailPageDto
import com.example.mailapp.service.MailStreamConsumer

/**
 * メール一覧・検索・SSEストリーミング取得のインターフェース。
 */
interface MailMessageQueryClient {

    /**
     * メール一覧（ページネーション・検索・ソート対応）の取得
     */
    @Throws(MailClientException::class)
    fun fetchMailPage(credentials: MailCredentials, query: MailPageQuery): MailPageDto

    /**
     * メール一覧（SSEストリーミング用）の取得
     */
    @Throws(MailClientException::class)
    fun streamMailPage(
        credentials: MailCredentials,
        query: MailPageQuery,
        chunkSize: Int,
        consumer: MailStreamConsumer
    )
}
