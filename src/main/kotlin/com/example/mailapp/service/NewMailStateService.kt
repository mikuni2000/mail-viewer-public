package com.example.mailapp.service

import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * アカウントごとのフォルダー uidNext および自身の MOVE/振り分けによる移動先 UID を
 * Redis（未構成時はインメモリ）に保持し、外部からの新着メール件数を判定するサービス。
 */
@Service
class NewMailStateService(
    @Autowired(required = false) private val stringRedisTemplate: StringRedisTemplate? = null
) {
    private val inMemoryUidNext = ConcurrentHashMap<String, ConcurrentHashMap<String, Long>>()
    private val inMemoryMovedUids = ConcurrentHashMap<String, MutableSet<Long>>()

    fun buildAccountKey(serverId: String?, username: String): String =
        "${serverId?.takeIf { it.isNotBlank() } ?: "default"}:$username"

    fun recordMovedDestUids(accountKey: String, targetFolder: String?, destUids: Collection<Long>?) {
        if (targetFolder.isNullOrBlank() || destUids.isNullOrEmpty()) return
        if (isExcludedRole(FolderRole.fromFolderName(targetFolder)) || isExcludedFolder(accountKey, targetFolder)) {
            return
        }
        val validUids = destUids.filter { it > 0L }
        if (validUids.isEmpty()) return

        val template = stringRedisTemplate
        if (template != null) {
            try {
                val key = movedKey(accountKey, targetFolder)
                template.opsForSet().add(key, *validUids.map { it.toString() }.toTypedArray())
                template.expire(key, MOVED_UIDS_TTL)
                return
            } catch (e: Exception) {
                log.warn("Failed to record movedDestUids in Redis, falling back to memory: {}", e.message)
            }
        }
        val set = inMemoryMovedUids.computeIfAbsent("$accountKey|$targetFolder") {
            ConcurrentHashMap.newKeySet()
        }
        set.addAll(validUids)
    }

    data class PendingUidNextEvaluation(
        val evaluatedFolders: List<FolderDto>,
        val commit: () -> Unit
    )

    /**
     * 現在のフォルダー一覧と前回保存済みの uidNext を比較し、外部新着件数 (recentCount) を計算して返す。
     * 本当の初回（保存済み uidNext が空）の場合は通知を出さず、現在値をベースラインとして保存する。
     */
    fun evaluateAndAdvanceUidNext(accountKey: String, folders: List<FolderDto>): List<FolderDto> {
        val evaluation = evaluateUidNext(accountKey, folders)
        evaluation.commit()
        return evaluation.evaluatedFolders
    }

    /**
     * 現在のフォルダー一覧と前回保存済みの uidNext を比較して外部新着件数を算出する（状態保存は commit() 呼び出し時に実行）。
     * HTTP レスポンス送信完了前にクライアントが切断・タイムアウトした場合に uidNext が先走りするのを防ぐために使用する。
     */
    fun evaluateUidNext(accountKey: String, folders: List<FolderDto>): PendingUidNextEvaluation {
        val prevMap = loadUidNextMap(accountKey)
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
            val movedUids = loadMovedUids(accountKey, fullName)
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
                deleteMovedUids(accountKey, excludedFolder)
            }
            for ((folderName, currentUidNext) in pruneTargets) {
                pruneMovedUids(accountKey, folderName, currentUidNext)
            }
            if (newUidNextEntries.isNotEmpty()) {
                saveUidNextMap(accountKey, newUidNextEntries)
            }
        }

        return PendingUidNextEvaluation(result, commitAction)
    }

    private fun isExcludedRole(role: FolderRole): Boolean = Companion.isExcludedRole(role)

    private fun isExcludedFolder(accountKey: String, folderFullName: String): Boolean {
        val template = stringRedisTemplate
        if (template != null) {
            try {
                val raw = template.opsForHash<String, String>().get(uidNextKey(accountKey), folderFullName)
                return raw?.toLongOrNull() == EXCLUDED_MARKER
            } catch (e: Exception) {
                log.warn("Failed to check excluded folder from Redis, falling back to memory: {}", e.message)
            }
        }
        return inMemoryUidNext[accountKey]?.get(folderFullName) == EXCLUDED_MARKER
    }

    private fun deleteMovedUids(accountKey: String, folderFullName: String) {
        val template = stringRedisTemplate
        if (template != null) {
            try {
                template.delete(movedKey(accountKey, folderFullName))
                return
            } catch (e: Exception) {
                log.warn("Failed to delete movedDestUids from Redis, falling back to memory: {}", e.message)
            }
        }
        inMemoryMovedUids.remove("$accountKey|$folderFullName")
    }

    private fun loadUidNextMap(accountKey: String): Map<String, Long> {
        val template = stringRedisTemplate
        if (template != null) {
            try {
                val raw = template.opsForHash<String, String>().entries(uidNextKey(accountKey))
                if (raw.isNotEmpty()) {
                    return raw.mapNotNull { (k, v) -> v.toLongOrNull()?.let { k to it } }.toMap()
                }
                return emptyMap()
            } catch (e: Exception) {
                log.warn("Failed to load uidNextMap from Redis: {}", e.message)
                throw e
            }
        }
        return inMemoryUidNext[accountKey]?.toMap() ?: emptyMap()
    }

    private fun saveUidNextMap(accountKey: String, entries: Map<String, Long>) {
        val template = stringRedisTemplate
        if (template != null) {
            try {
                val key = uidNextKey(accountKey)
                val stringEntries = entries.mapValues { (_, v) -> v.toString() }
                template.opsForHash<String, String>().putAll(key, stringEntries)
                template.expire(key, UID_NEXT_TTL)
                return
            } catch (e: Exception) {
                log.warn("Failed to save uidNextMap to Redis, falling back to memory: {}", e.message)
            }
        }
        val map = inMemoryUidNext.computeIfAbsent(accountKey) { ConcurrentHashMap() }
        map.putAll(entries)
    }

    private fun loadMovedUids(accountKey: String, folderFullName: String): Set<Long> {
        val template = stringRedisTemplate
        if (template != null) {
            try {
                val key = movedKey(accountKey, folderFullName)
                val members = template.opsForSet().members(key) ?: emptySet()
                return members.mapNotNull { it.toLongOrNull() }.toSet()
            } catch (e: Exception) {
                log.warn("Failed to load movedDestUids from Redis, falling back to memory: {}", e.message)
            }
        }
        val memKey = "$accountKey|$folderFullName"
        val set = inMemoryMovedUids[memKey] ?: return emptySet()
        return set.toSet()
    }

    private fun pruneMovedUids(accountKey: String, folderFullName: String, currentUidNext: Long) {
        val template = stringRedisTemplate
        if (template != null) {
            try {
                val key = movedKey(accountKey, folderFullName)
                val members = template.opsForSet().members(key) ?: emptySet()
                val toRemove = members.mapNotNull { it.toLongOrNull() }
                    .filter { it < currentUidNext }
                    .map { it.toString() }
                    .toTypedArray()
                if (toRemove.isNotEmpty()) {
                    template.opsForSet().remove(key, *toRemove)
                }
                return
            } catch (e: Exception) {
                log.warn("Failed to prune movedDestUids from Redis, falling back to memory: {}", e.message)
            }
        }
        val memKey = "$accountKey|$folderFullName"
        val set = inMemoryMovedUids[memKey] ?: return
        set.removeIf { it < currentUidNext }
        if (set.isEmpty()) {
            inMemoryMovedUids.remove(memKey, set)
        }
    }

    private fun uidNextKey(accountKey: String): String = "mail:newstate:uidnext:$accountKey"

    private fun movedKey(accountKey: String, folderFullName: String): String =
        "mail:newstate:moved:$accountKey:$folderFullName"

    companion object {
        private val log = LoggerFactory.getLogger(NewMailStateService::class.java)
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
