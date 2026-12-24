package com.example.mailapp.service

import com.example.mailapp.dto.MailPageMetaDto
import com.example.mailapp.dto.MailSummaryDto

/**
 * メール一覧のストリーミング読み込み用コールバックインターフェース
 */
interface MailStreamConsumer {
    /**
     * ページネーションおよびフォルダー通数などのメタ情報が確定した際に呼び出される
     */
    @Throws(Exception::class)
    fun onMeta(meta: MailPageMetaDto)

    /**
     * チャンク（例: 5件単位）のメールサマリーが取得完了するたびに順次呼び出される
     */
    @Throws(Exception::class)
    fun onChunk(chunkIndex: Int, emails: List<MailSummaryDto>)

    /**
     * 全チャンクの送信・読み込みが完了した際に呼び出される
     */
    @Throws(Exception::class)
    fun onComplete(totalLoaded: Int)

    /**
     * 次ページ分の先読み（プリフェッチ）が完了した際に呼び出される（任意実装）
     */
    @Throws(Exception::class)
    fun onPrefetch(emails: List<MailSummaryDto>?) {
    }

    /**
     * クライアント側で接続が切断されたか、処理がキャンセルされたかを判定する
     */
    fun isCancelled(): Boolean
}
