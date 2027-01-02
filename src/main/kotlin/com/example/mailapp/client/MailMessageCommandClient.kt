package com.example.mailapp.client

import com.example.mailapp.dto.DispatchOptions
import com.example.mailapp.dto.DispatchResultDto
import com.example.mailapp.dto.MoveResultDto
import java.io.InputStream

/**
 * メッセージ更新系操作（フラグ・既読・削除・移動・振り分け・EML APPEND）のインターフェース。
 */
interface MailMessageCommandClient {

    /**
     * メールのスター（Flagged）状態を一括更新（単数・複数共通）
     */
    @Throws(MailClientException::class)
    fun setMessagesFlagged(
        credentials: MailCredentials,
        folderName: String,
        uids: List<Long>,
        flagged: Boolean
    ): Boolean

    /**
     * メールの既読（Seen）状態を一括更新（単数・複数共通）
     */
    @Throws(MailClientException::class)
    fun setMessagesSeen(
        credentials: MailCredentials,
        folderName: String,
        uids: List<Long>,
        seen: Boolean
    ): Boolean

    /**
     * フォルダー内の全メールの既読（Seen）状態を一括更新
     */
    @Throws(MailClientException::class)
    fun setFolderMessagesSeen(
        credentials: MailCredentials,
        folderName: String,
        seen: Boolean
    ): Boolean

    /**
     * 複数メールの一括削除（ごみ箱への移動）
     */
    @Throws(MailClientException::class)
    fun deleteMessages(
        credentials: MailCredentials,
        folderName: String,
        uids: List<Long>
    ): Boolean

    /**
     * メッセージのフォルダー間移動
     */
    @Throws(MailClientException::class)
    fun moveMessages(
        credentials: MailCredentials,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>
    ): Boolean

    /**
     * メッセージのフォルダー間移動を実行し、COPYUID により移動先フォルダーで採番された新UID一覧を含む結果DTOを返却する
     */
    @Throws(MailClientException::class)
    fun moveMessagesWithResult(
        credentials: MailCredentials,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>
    ): MoveResultDto {
        val ok = moveMessages(credentials, sourceFolderName, targetFolderName, uids)
        return MoveResultDto(ok, uids.size, targetFolderName, emptyList())
    }

    /**
     * メールの振り分け処理（単数・複数共通）
     */
    @Throws(MailClientException::class)
    fun dispatchMessages(
        credentials: MailCredentials,
        sourceFolder: String,
        uids: List<Long>,
        options: DispatchOptions
    ): DispatchResultDto

    /**
     * .eml データを指定フォルダーへ APPEND（アップロード）
     */
    @Throws(MailClientException::class)
    fun appendEml(
        credentials: MailCredentials,
        folderName: String,
        emlStream: InputStream
    ): Boolean = false
}
