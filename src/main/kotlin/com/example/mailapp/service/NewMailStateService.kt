package com.example.mailapp.service

import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.service.cache.InMemoryNewMailStateStore
import com.example.mailapp.service.cache.NewMailStateStore
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * アカウントごとのフォルダー uidNext および自身の MOVE/振り分けによる移動先 UID を
 * `cache.type` に従い [NewMailStateStore]（Redis / インメモリ）で保持し、外部からの新着メール件数を判定するサービス。
 */
@Service
class NewMailStateService @Autowired constructor(
    private val store: NewMailStateStore
) {
    constructor() : this(InMemoryNewMailStateStore())

    fun storageType(): String = store.storageType()

    fun buildAccountKey(serverId: String?, username: String): String =
        "${serverId?.takeIf { it.isNotBlank() } ?: "default"}:$username"

    fun recordMovedDestUids(accountKey: String, targetFolder: String?, destUids: Collection<Long>?) {
        if (targetFolder.isNullOrBlank() || destUids.isNullOrEmpty()) return
        if (isExcludedRole(FolderRole.fromFolderName(targetFolder)) || isExcludedFolder(accountKey, targetFolder)) {
            return
        }
        val validUids = destUids.filter { it > 0L }
        if (validUids.isEmpty()) return
        store.addMovedUids(accountKey, targetFolder, validUids, MOVED_UIDS_TTL)
    }

    data class PendingUidNextEvaluation(
        val evaluatedFolders: List<FolderDto>,
        val commit: () -> Unit
    )

    /**
     * 現在のフォルダー一覧と前回保存済みの uidNext を比較して外部新着件数を算出する（状態保存は commit() 呼び出し時に実行）。
     * 本当の初回（保存済み uidNext が空）の場合は通知を出さず、現在値をベースラインとして保存する。
     * HTTP レスポンス送信完了前にクライアントが切断・タイムアウトした場合に uidNext が先走りするのを防ぐために使用する。
     */
    fun evaluateUidNext(accountKey: String, folders: List<FolderDto>): PendingUidNextEvaluation {
        val prevMap = store.loadUidNextMap(accountKey)
        val isBaselineInit = prevMap.isEmpty()

        val newUidNextEntries = mutableMapOf<String, Long>()
        val excludedToDelete = mutableListOf<String>()
        val pruneTargets = mutableListOf<Pair<String, Long>>()

        val result = folders.map { folder ->
            val fullName = folder.fullName
            if (fullName.isNullOrBlank() || !folder.holdsMessages) {
                return@map folder.copy(recentCount = 0)
            }

            if (isExcludedRole(folder.role)) {
                newUidNextEntries[fullName] = EXCLUDED_MARKER
                if (prevMap[fullName] != EXCLUDED_MARKER) {
                    excludedToDelete.add(fullName)
                }
                return@map folder.copy(recentCount = 0)
            }

            val currentUidNext = folder.uidNext ?: return@map folder.copy(recentCount = 0)

            newUidNextEntries[fullName] = currentUidNext

            if (isBaselineInit) {
                return@map folder.copy(recentCount = 0)
            }

            val prevUidNext = prevMap[fullName]
            if (prevUidNext == null || prevUidNext < 0L || currentUidNext <= prevUidNext) {
                return@map folder.copy(recentCount = 0)
            }

            val span = (currentUidNext - prevUidNext).toInt().coerceAtLeast(0)
            val movedUids = store.loadMovedUids(accountKey, fullName)
            if (movedUids.isNotEmpty()) {
                pruneTargets.add(fullName to currentUidNext)
            }
            var ownMovedInSpan = 0
            if (movedUids.isNotEmpty()) {
                for (u in prevUidNext until currentUidNext) {
                    if (movedUids.contains(u)) {
                        ownMovedInSpan++
                    }
                }
            }
            val externalNewCount = (span - ownMovedInSpan).coerceAtLeast(0)
            folder.copy(recentCount = externalNewCount)
        }

        val commitAction: () -> Unit = {
            for (excludedFolder in excludedToDelete) {
                store.deleteMovedUids(accountKey, excludedFolder)
            }
            for ((folderName, currentUidNext) in pruneTargets) {
                store.pruneMovedUids(accountKey, folderName, currentUidNext)
            }
            if (newUidNextEntries.isNotEmpty()) {
                store.saveUidNextMap(accountKey, newUidNextEntries, UID_NEXT_TTL)
            }
        }

        return PendingUidNextEvaluation(result, commitAction)
    }

    private fun isExcludedRole(role: FolderRole): Boolean = Companion.isExcludedRole(role)

    private fun isExcludedFolder(accountKey: String, folderFullName: String): Boolean =
        store.getUidNextEntry(accountKey, folderFullName) == EXCLUDED_MARKER

    companion object {
        internal val UID_NEXT_TTL: Duration = Duration.ofDays(30)
        internal val MOVED_UIDS_TTL: Duration = Duration.ofHours(1)
        private const val EXCLUDED_MARKER = -1L

        /**
         * 新着チェック・通知の対象外とするシステムフォルダーロールかどうかを返す。
         */
        fun isExcludedRole(role: FolderRole): Boolean =
            role == FolderRole.TRASH ||
                role == FolderRole.SENT ||
                role == FolderRole.DRAFTS ||
                role == FolderRole.JUNK ||
                role == FolderRole.ARCHIVE
    }
}
