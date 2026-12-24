package com.example.mailapp.client

import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.QuotaDto
import com.example.mailapp.dto.SortRuleDto
import com.example.mailapp.dto.SortRuleTestChunkResponse

/**
 * フォルダー管理・QUOTA・フォルダー単位UID取得・振り分けドライランのインターフェース。
 */
interface MailFolderClient {

    /**
     * フォルダー一覧を取得
     */
    @Throws(MailClientException::class)
    fun fetchFolders(credentials: MailCredentials): List<FolderDto>

    /**
     * フォルダー別の通数情報（総通数・未読通数）を含むフォルダー一覧を取得
     */
    @Throws(MailClientException::class)
    fun fetchFolderCounts(credentials: MailCredentials): List<FolderDto>

    /**
     * 新規フォルダー作成
     */
    @Throws(MailClientException::class)
    fun createFolder(credentials: MailCredentials, folderName: String)

    /**
     * フォルダー名変更
     */
    @Throws(MailClientException::class)
    fun renameFolder(credentials: MailCredentials, oldName: String, newName: String)

    /**
     * フォルダー削除
     */
    @Throws(MailClientException::class)
    fun deleteFolder(credentials: MailCredentials, folderName: String)

    /**
     * フォルダー内の全メールUID一覧を取得
     */
    @Throws(MailClientException::class)
    fun fetchFolderUids(credentials: MailCredentials, folderName: String): List<Long>

    /**
     * 指定ルールリストに対する振り分けテスト（ドライラン）チャンク処理
     */
    @Throws(MailClientException::class)
    fun testSortRulesChunk(
        credentials: MailCredentials,
        folderName: String,
        uids: List<Long>,
        rules: List<SortRuleDto>
    ): SortRuleTestChunkResponse = SortRuleTestChunkResponse()

    /**
     * IMAP QUOTA (RFC 2087) によるメールボックス容量情報を取得
     */
    @Throws(MailClientException::class)
    fun fetchQuota(credentials: MailCredentials): QuotaDto
}
