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

    /** 削除時にごみ箱移動ではなく完全消去（永久削除）を行うか */
    fun isPermanentDelete(): Boolean = this == TRASH

    /** メール移動（手動移動の移動元・移動先）が禁止されるか */
    fun isMoveRestricted(): Boolean = this == SENT || this == DRAFTS

    /** 振り分け（移動元）が禁止されるか */
    fun isDispatchRestricted(): Boolean = this == SENT || this == DRAFTS || this == TRASH

    /** ヘッダーキャッシュから除外すべきフォルダーか */
    fun isCacheExcluded(): Boolean = this == DRAFTS || this == JUNK || this == TRASH

    /** 送信済みまたは下書き（差出人ではなく宛先を表示するフォルダー）か */
    fun isSentOrDrafts(): Boolean = this == SENT || this == DRAFTS

    /** 迷惑メールフォルダーか */
    fun isSpam(): Boolean = this == JUNK

    /** ユーザーによる名前変更・削除が禁止されるシステム予約フォルダーか */
    fun isSystem(): Boolean = this != OTHER

    companion object {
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
