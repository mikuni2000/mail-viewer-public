package com.example.mailapp.dto

/**
 * メッセージ一括操作（フラグ更新・既読更新・移動・削除・振り分け）の共通リクエストDTO
 */
@JvmRecord
data class BatchMessageRequest(
    val folder: String?,
    val targetFolder: String?,
    val uids: List<Long?>?,
    val uid: Long?,
    val flagged: Boolean?,
    val seen: Boolean?,
    val all: Boolean?,
    val includeFlagged: Boolean?
) {
    /**
     * クエリパラメータまたはリクエストボディから対象フォルダー名を解決する
     */
    fun resolveFolder(queryFolder: String?): String? {
        if (!queryFolder.isNullOrBlank()) {
            return queryFolder
        }
        return if (!folder.isNullOrBlank()) folder else null
    }

    /**
     * クエリパラメータまたはリクエストボディから移動先フォルダー名を解決する
     */
    fun resolveTargetFolder(queryTargetFolder: String?): String? {
        if (!queryTargetFolder.isNullOrBlank()) {
            return queryTargetFolder
        }
        return if (!targetFolder.isNullOrBlank()) targetFolder else null
    }

    /**
     * uids 配列または単一 uid フィールドから対象 UID リストを解決する
     */
    fun resolveUids(): List<Long> {
        if (!uids.isNullOrEmpty()) {
            return uids.filterNotNull()
        }
        if (uid != null) {
            return listOf(uid)
        }
        return emptyList()
    }

    /**
     * クエリパラメータまたはリクエストボディから flagged 状態を解決する
     */
    fun resolveFlagged(queryFlagged: Boolean?): Boolean {
        if (queryFlagged != null) {
            return queryFlagged
        }
        return flagged == true
    }

    /**
     * クエリパラメータまたはリクエストボディから seen 状態を解決する
     */
    fun resolveSeen(querySeen: Boolean?): Boolean {
        if (querySeen != null) {
            return querySeen
        }
        return seen == true
    }

    fun toDispatchOptions(): DispatchOptions =
        DispatchOptions(
            includeFlagged = includeFlagged == true
        )

    /**
     * フォルダー全件対象フラグ（all: true）かどうかを判定する
     */
    @com.fasterxml.jackson.annotation.JsonIgnore
    fun isAllMessages(): Boolean = all == true
}
