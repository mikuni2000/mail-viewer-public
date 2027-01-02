package com.example.mailapp.dto

/**
 * IMAP フォルダーの特殊用途（Role）。
 * RFC 6154 (IMAP SPECIAL-USE Extension) の属性およびフォルダー名パターンに基づいて判定されます。
 */
enum class FolderRole {
    INBOX,
    TRASH,
    SENT,
    DRAFTS,
    JUNK,
    ARCHIVE,
    OTHER;

    /** 削除が禁止されるか（完全に消えるのを防ぐため、ごみ箱のメールは削除できない） */
    fun isDeleteRestricted(): Boolean = this == TRASH

    /** メール移動（手動移動の移動元）が禁止されるか */
    fun isMoveRestricted(): Boolean = this == SENT || this == DRAFTS

    /** 指定の移動先へ手動移動できるか（送信済み・下書きは移動元不可。送信済みへの移動はごみ箱からの復元のみ許可） */
    fun canMoveTo(destination: FolderRole): Boolean {
        if (isMoveRestricted()) return false
        if (destination == DRAFTS) return false
        if (destination == SENT) return this == TRASH
        return true
    }

    /** 振り分け（移動元）が禁止されるか */
    fun isDispatchRestricted(): Boolean = this == SENT || this == DRAFTS || this == TRASH

    /** ヘッダーキャッシュから除外すべきフォルダーか */
    fun isCacheExcluded(): Boolean = this == DRAFTS || this == TRASH || this == JUNK

    /** 送信済みまたは下書き（差出人ではなく宛先を表示するフォルダー）か */
    fun isSentOrDrafts(): Boolean = this == SENT || this == DRAFTS

    /** 迷惑メールフォルダーか */
    fun isSpam(): Boolean = this == JUNK

    /** ユーザーによる名前変更・削除が禁止されるシステム予約フォルダーか */
    fun isSystem(): Boolean = this != OTHER

    companion object {
        /** 同じフォルダーか。大文字・小文字を区別しないのは INBOX だけ（RFC 3501） */
        fun isSameFolder(a: String, b: String): Boolean =
            a.equals(b, ignoreCase = a.equals("INBOX", ignoreCase = true))

        /**
         * フォルダー名文字列からの簡易判定（テストおよびフォールバック用）
         * 安全のため、アーカイブおよび INBOX 以外は名前による判定を行わず、
         * RFC 6154 SPECIAL-USE 属性のみでロールを決定します。
         */
        fun fromFolderName(folderName: String?): FolderRole {
            if (folderName.isNullOrBlank()) {
                return OTHER
            }
            val lower = folderName.trim().lowercase()
            if (lower == "inbox") {
                return INBOX
            }
            if (lower.contains("archive") || lower.contains("アーカイブ")) {
                return ARCHIVE
            }
            return OTHER
        }
    }
}
