package com.example.mailapp.client

import com.example.mailapp.dto.AttachmentData
import com.example.mailapp.dto.AttachmentStream
import com.example.mailapp.dto.MailDetailDto
import java.io.ByteArrayInputStream

/**
 * メール詳細・添付ファイル・生データ（.eml）取得のインターフェース。
 */
interface MailMessageDetailClient {

    /**
     * メール詳細（本文・ヘッダー情報・添付ファイルメタデータ等）の取得
     */
    @Throws(MailClientException::class)
    fun fetchMailDetailByUid(credentials: MailCredentials, folderName: String, uid: Long): MailDetailDto?

    /**
     * メール詳細を取得し、読み取り終えた時点で [onFetched] に渡す。
     * フォルダーを閉じるための往復を待たずに結果を返せるよう、閉じる処理は [onFetched] の後に行う。
     */
    @Throws(MailClientException::class)
    fun fetchMailDetailByUid(
        credentials: MailCredentials,
        folderName: String,
        uid: Long,
        onFetched: (MailDetailDto) -> Unit
    )

    /**
     * 添付ファイルデータの取得
     */
    @Throws(MailClientException::class)
    fun fetchAttachment(
        credentials: MailCredentials,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentData?

    /**
     * 添付ファイルデータのストリーミング取得（呼び出し側でクローズすること）
     */
    @Throws(MailClientException::class)
    fun openAttachmentStream(
        credentials: MailCredentials,
        folderName: String,
        uid: Long,
        targetIndex: Int
    ): AttachmentStream? {
        val data = fetchAttachment(credentials, folderName, uid, targetIndex) ?: return null
        return AttachmentStream(data.fileName, data.contentType, ByteArrayInputStream(data.data))
    }

    /**
     * メール生データ（.eml）のストリーミング取得（呼び出し側でクローズすること）
     */
    @Throws(MailClientException::class)
    fun openEmlStream(credentials: MailCredentials, folderName: String, uid: Long): AttachmentStream? = null
}
