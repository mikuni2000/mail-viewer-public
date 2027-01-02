package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.security.SessionAccountResolver
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.info.BuildProperties
import org.springframework.core.env.Environment
import org.springframework.core.io.ClassPathResource
import org.springframework.data.redis.core.ScanOptions
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * `/api/debug/info` 向けの診断情報（ビルド・セッション・Redis・非機密環境変数）組み立てサービス。
 */
@Service
class DebugInfoService @Autowired constructor(
    private val accountResolver: SessionAccountResolver,
    @Value("\${server.servlet.session.timeout:6h}") private val sessionIdleTimeout: Duration = Duration.ofHours(6),
    @Autowired(required = false) private val environment: Environment? = null,
    @Autowired(required = false) private val stringRedisTemplate: StringRedisTemplate? = null,
    @Autowired(required = false) private val buildProperties: BuildProperties? = null,
    @Autowired(required = false) private val newMailStateService: NewMailStateService? = null,
    @Autowired(required = false) private val oauthBffService: OAuthBffService? = null,
    @Autowired(required = false) private val imapProperties: ImapProperties? = null
) {

    fun buildDebugInfo(request: HttpServletRequest): com.example.mailapp.dto.DebugInfoResponseDto {
        val sections = mutableListOf<com.example.mailapp.dto.DebugSectionDto>()
        val jstFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z")
            .withZone(ZoneId.of("Asia/Tokyo"))
        val buildTimeStr = buildProperties?.time?.let { instant ->
            jstFormatter.format(instant)
        } ?: "不明"
        val commitHash = buildProperties?.get("commit")?.trim()?.takeIf { it.isNotEmpty() } ?: "不明"
        sections.add(
            com.example.mailapp.dto.DebugSectionDto(
                id = "build",
                title = "バックエンド ビルド情報",
                entries = linkedMapOf(
                    "バージョン" to (buildProperties?.version ?: "不明"),
                    "コミット" to commitHash,
                    "ビルド日時" to buildTimeStr
                )
            )
        )
        appendSessionDebugSection(sections, request, jstFormatter)
        appendRedisDebugSections(sections)

        val envMap = collectEnvDebugMap()
        sections.add(
            com.example.mailapp.dto.DebugSectionDto(
                id = "env",
                title = "環境変数（非機密）",
                entries = envMap
            )
        )

        return com.example.mailapp.dto.DebugInfoResponseDto(
            sections = sections,
            env = envMap
        )
    }

    private fun appendSessionDebugSection(
        sections: MutableList<com.example.mailapp.dto.DebugSectionDto>,
        request: HttpServletRequest,
        jstFormatter: DateTimeFormatter
    ) {
        val entries = linkedMapOf<String, Any>()
        val session = request.getSession(false)
        val activeAccount = accountResolver.peekActiveAccount(request, session)
        val configuredIdleStr = formatDurationJa(sessionIdleTimeout)
        val maxSessionLifetime = accountResolver.maxSessionLifetime
        val maxLifetimeEnabled = !maxSessionLifetime.isZero && !maxSessionLifetime.isNegative
        val configuredMaxStr = if (maxLifetimeEnabled) formatDurationJa(maxSessionLifetime) else "無制限"

        val appUser = oauthBffService?.getAppUser(session)
        val accounts = accountResolver.getAccountsMap(session)

        if (session != null && (appUser != null || activeAccount != null)) {
            val nowMs = System.currentTimeMillis()
            val maxInactiveSec = session.maxInactiveInterval

            if (appUser != null) {
                entries["OIDC ユーザー"] = "${appUser.displayName} (${appUser.providerId})"
                if (appUser.loginTime > 0) {
                    entries["ログイン日時（OIDC 共通）"] = jstFormatter.format(Instant.ofEpochMilli(appUser.loginTime))
                }
                appendIdleExpireEntry(entries, maxInactiveSec, session.lastAccessedTime, nowMs, configuredIdleStr, jstFormatter)
                if (maxLifetimeEnabled && appUser.loginTime > 0) {
                    entries["絶対有効期限（長・OIDC 共通）"] =
                        formatMaxExpire(appUser.loginTime, maxSessionLifetime, nowMs, configuredMaxStr, jstFormatter)
                } else {
                    entries["絶対有効期限（長・OIDC 共通）"] = configuredMaxStr
                }
            } else if (accounts.size > 1) {
                appendIdleExpireEntry(entries, maxInactiveSec, session.lastAccessedTime, nowMs, configuredIdleStr, jstFormatter)
                val usernameCounts = accounts.values.groupingBy { it.username ?: "" }.eachCount()
                for (acc in accounts.values) {
                    val uname = acc.username?.takeIf { it.isNotBlank() } ?: acc.id ?: "account"
                    val baseName = if ((usernameCounts[uname] ?: 0) > 1 && !acc.serverId.isNullOrBlank()) {
                        "${acc.serverId}:$uname"
                    } else {
                        uname
                    }
                    val activeSuffix = if (acc.id == activeAccount?.id) "・選択中" else ""
                    val key = "絶対有効期限（$baseName$activeSuffix）"
                    entries[key] = if (maxLifetimeEnabled && acc.loginTime > 0) {
                        val expireStr = formatMaxExpire(acc.loginTime, maxSessionLifetime, nowMs, configuredMaxStr, jstFormatter)
                        val loginStr = jstFormatter.format(Instant.ofEpochMilli(acc.loginTime))
                        "$expireStr / ログイン: $loginStr"
                    } else if (acc.loginTime > 0) {
                        "$configuredMaxStr / ログイン: ${jstFormatter.format(Instant.ofEpochMilli(acc.loginTime))}"
                    } else {
                        configuredMaxStr
                    }
                }
            } else if (activeAccount != null) {
                if (activeAccount.loginTime > 0) {
                    entries["ログイン日時"] = jstFormatter.format(Instant.ofEpochMilli(activeAccount.loginTime))
                }
                appendIdleExpireEntry(entries, maxInactiveSec, session.lastAccessedTime, nowMs, configuredIdleStr, jstFormatter)
                if (maxLifetimeEnabled && activeAccount.loginTime > 0) {
                    entries["絶対有効期限（長）"] =
                        formatMaxExpire(activeAccount.loginTime, maxSessionLifetime, nowMs, configuredMaxStr, jstFormatter)
                } else {
                    entries["絶対有効期限（長）"] = configuredMaxStr
                }
            }
        } else {
            entries["ログイン状態"] = "未ログイン"
            entries["アイドル有効期限（短）"] = "設定: ${configuredIdleStr}（無操作で失効）"
            entries["絶対有効期限（長）"] = "設定: ${configuredMaxStr}（ログインからの上限）"
        }

        sections.add(
            com.example.mailapp.dto.DebugSectionDto(
                id = "session",
                title = "セッション情報",
                entries = entries
            )
        )
    }

    private fun appendIdleExpireEntry(
        entries: MutableMap<String, Any>,
        maxInactiveSec: Int,
        lastAccessedTimeMs: Long,
        nowMs: Long,
        configuredIdleStr: String,
        jstFormatter: DateTimeFormatter
    ) {
        if (maxInactiveSec > 0) {
            val baseTimeMs = if (lastAccessedTimeMs > 0) lastAccessedTimeMs else nowMs
            val idleExpireMs = baseTimeMs + maxInactiveSec * 1000L
            val idleDurationLabel = formatDurationJa(Duration.ofSeconds(maxInactiveSec.toLong()))
            entries["アイドル有効期限（短）"] =
                "${jstFormatter.format(Instant.ofEpochMilli(idleExpireMs))}（設定: ${idleDurationLabel} / 無操作で失効）"
        } else {
            entries["アイドル有効期限（短）"] = "無制限（設定: ${configuredIdleStr}）"
        }
    }

    private fun formatMaxExpire(
        loginTimeMs: Long,
        maxSessionLifetime: Duration,
        nowMs: Long,
        configuredMaxStr: String,
        jstFormatter: DateTimeFormatter
    ): String {
        val maxExpireMs = loginTimeMs + maxSessionLifetime.toMillis()
        val remainingMs = (maxExpireMs - nowMs).coerceAtLeast(0L)
        val remainingLabel = formatDurationJa(Duration.ofMillis(remainingMs))
        return "${jstFormatter.format(Instant.ofEpochMilli(maxExpireMs))}（残り ${remainingLabel} / 上限: ${configuredMaxStr}）"
    }

    private fun formatDurationJa(duration: Duration): String {
        val totalMinutes = (duration.seconds / 60L).coerceAtLeast(0L)
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return when {
            hours > 0 && minutes > 0 -> "${hours}時間${minutes}分"
            hours > 0 -> "${hours}時間"
            minutes > 0 -> "${minutes}分"
            else -> "${duration.seconds.coerceAtLeast(0L)}秒"
        }
    }

    private fun collectEnvDebugMap(): LinkedHashMap<String, String> {
        val envMap = linkedMapOf<String, String>()
        val sensitiveTokens = listOf("PASSWORD", "SECRET", "KEY", "TOKEN", "CREDENTIAL", "PRIVATE")
        val propLineRegex = Regex("""^\s*([a-zA-Z0-9._-]+)\s*=\s*.*\$\{([A-Z0-9_]+)(?::([^}]*))?\}""")

        val resource = ClassPathResource("application.properties")
        if (resource.exists()) {
            resource.inputStream.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                    val match = propLineRegex.find(trimmed) ?: continue
                    val propKey = match.groupValues[1]
                    val envKey = match.groupValues[2]
                    val literalDefault = match.groupValues[3]

                    if (envMap.containsKey(envKey)) continue

                    if (sensitiveTokens.any { envKey.contains(it, ignoreCase = true) }) {
                        envMap[envKey] = "(機密情報のため非表示)"
                        continue
                    }

                    val v = System.getenv(envKey)
                    if (!v.isNullOrBlank()) {
                        envMap[envKey] = if (literalDefault.isNotBlank()) "$v (既定: $literalDefault)" else v
                    } else {
                        val defaultVal = (environment?.getProperty(propKey) ?: literalDefault)
                            .takeIf { it.isNotBlank() }
                        envMap[envKey] = if (defaultVal != null) "(未設定 / 既定: $defaultVal)" else "(未設定)"
                    }
                }
            }
        }
        return envMap
    }

    private fun appendRedisDebugSections(sections: MutableList<com.example.mailapp.dto.DebugSectionDto>) {
        val cacheType = environment?.getProperty("cache.type") ?: "in-memory"
        val sessionStoreType = environment?.getProperty("spring.session.store-type") ?: "none"
        val template = stringRedisTemplate
        val redisEnabled = cacheType.equals("redis", ignoreCase = true) ||
            sessionStoreType.equals("redis", ignoreCase = true)

        val newMailStateMode = when (newMailStateService?.storageType()) {
            "redis" -> "Redis ($NEW_STATE_PREFIX*)"
            "in-memory" -> "インメモリ"
            else -> "無効"
        }

        if (template == null || !redisEnabled) {
            val statusMap = linkedMapOf<String, Any>(
                "接続状態" to if (template == null) "無効 (StringRedisTemplate 未構成)" else "未使用 (in-memory モード)",
                "キャッシュ方式" to cacheType,
                "セッションストア" to sessionStoreType,
                "新着判定状態" to newMailStateMode
            )
            sections.add(
                com.example.mailapp.dto.DebugSectionDto(
                    id = "redis",
                    title = "Redis キャッシュ・永続化状態",
                    entries = statusMap
                )
            )
            return
        }

        val sessionNamespace = environment?.getProperty("spring.session.redis.namespace")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "mail:session"
        val knownServerIds = imapProperties?.registeredServerIds() ?: emptySet()

        try {
            val result = template.execute { conn ->
                val ping = conn.ping() ?: "UNKNOWN"
                val dbSize = conn.serverCommands().dbSize() ?: 0L
                val persistenceInfo = conn.serverCommands().info("persistence")
                val memoryInfo = conn.serverCommands().info("memory")

                val lastSaveEpoch = persistenceInfo?.getProperty("rdb_last_save_time")?.toLongOrNull()
                    ?: conn.serverCommands().lastSave()
                val changesSinceSave = persistenceInfo?.getProperty("rdb_changes_since_last_save") ?: "-"
                val bgsaveInProgress = persistenceInfo?.getProperty("rdb_bgsave_in_progress") == "1"
                val usedMemory = memoryInfo?.getProperty("used_memory_human") ?: "-"

                val scanOptions = ScanOptions.scanOptions().count(1000).build()
                val (typeMap, accountMap) = conn.keyCommands().scan(scanOptions).use { cursor ->
                    val keySequence = sequence {
                        while (cursor.hasNext()) {
                            yield(String(cursor.next(), StandardCharsets.UTF_8))
                        }
                    }
                    collectRedisKeyStats(keySequence, sessionNamespace, knownServerIds, DEFAULT_MAX_SCAN_KEYS)
                }

                val lastSaveLabel = if (lastSaveEpoch != null && lastSaveEpoch > 0L) {
                    val jst = ZoneId.of("Asia/Tokyo")
                    val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss (z)")
                    Instant.ofEpochSecond(lastSaveEpoch).atZone(jst).format(fmt)
                } else {
                    "(未保存)"
                }

                val statusMap = linkedMapOf(
                    "接続状態" to "CONNECTED ($ping)",
                    "キャッシュ方式" to cacheType,
                    "セッションストア" to sessionStoreType,
                    "新着判定状態" to newMailStateMode,
                    "保存済みキー数 (dbSize)" to "$dbSize 件",
                    "最終 RDB 保存日時" to lastSaveLabel,
                    "前回保存からの変更数" to if (bgsaveInProgress) "$changesSinceSave 件 (BGSAVE 実行中)" else "$changesSinceSave 件",
                    "メモリ使用量" to usedMemory
                )

                Triple(statusMap, typeMap, accountMap)
            }

            if (result != null) {
                sections.add(com.example.mailapp.dto.DebugSectionDto("redis", "Redis キャッシュ・永続化状態", result.first))
                sections.add(com.example.mailapp.dto.DebugSectionDto("redisKeysByType", "Redis キー内訳（種類別）", result.second))
                sections.add(com.example.mailapp.dto.DebugSectionDto("redisKeysByAccount", "Redis キー内訳（アカウント別）", result.third))
            }
        } catch (e: Exception) {
            log.warn("Failed to inspect Redis status for /api/debug/info: {}", e.message)
            sections.add(
                com.example.mailapp.dto.DebugSectionDto(
                    id = "redis",
                    title = "Redis キャッシュ・永続化状態",
                    entries = linkedMapOf(
                        "接続状態" to "ERROR (${e.message ?: "接続失敗"})",
                        "キャッシュ方式" to cacheType,
                        "セッションストア" to sessionStoreType
                    )
                )
            )
        }
    }

    internal fun collectRedisKeyStats(
        keys: Sequence<String>,
        sessionNamespace: String,
        knownServerIds: Set<String> = emptySet(),
        maxScanKeys: Int = DEFAULT_MAX_SCAN_KEYS
    ): Pair<LinkedHashMap<String, String>, LinkedHashMap<String, String>> {
        var headerCount = 0
        var sortCount = 0
        var sortRulesCount = 0
        var domainInfoCount = 0
        var aiAnalysisCount = 0
        var newStateCount = 0
        var loginHistoryCount = 0
        var vaultCount = 0
        var oidcCount = 0
        var sessionCount = 0
        var otherCount = 0
        var scannedCount = 0
        var truncated = false

        // アカウント別集計: account -> [header, sort, sortRules, newstate, aiAnalysis]
        val accountCounts = sortedMapOf<String, IntArray>()
        fun incAccount(rawAccount: String, idx: Int) {
            val key = normalizeAccountKey(rawAccount).ifBlank { "(unknown)" }
            val arr = accountCounts.getOrPut(key) { IntArray(5) }
            arr[idx]++
        }

        val sortedServerIds = knownServerIds
            .asSequence()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedByDescending { it.length }
            .toList()

        val sessionPrefix = "$sessionNamespace:"
        for (key in keys) {
            if (scannedCount >= maxScanKeys) {
                truncated = true
                break
            }
            scannedCount++
            when {
                key.startsWith(HEADER_PREFIX) -> {
                    headerCount++
                    incAccount(extractUserKey(key.removePrefix(HEADER_PREFIX), sortedServerIds), 0)
                }
                key.startsWith(SORT_PREFIX) -> {
                    sortCount++
                    incAccount(extractUserKey(key.removePrefix(SORT_PREFIX), sortedServerIds), 1)
                }
                key.startsWith(SENDER_RULES_PREFIX) -> {
                    sortRulesCount++
                    incAccount(key.removePrefix(SENDER_RULES_PREFIX), 2)
                }
                key.startsWith(DOMAIN_INFO_PREFIX) -> domainInfoCount++
                key.startsWith(AI_ANALYSIS_PREFIX) -> {
                    aiAnalysisCount++
                    incAccount(extractUserKey(key.removePrefix(AI_ANALYSIS_PREFIX), sortedServerIds), 4)
                }
                key.startsWith(NEW_STATE_PREFIX) -> {
                    newStateCount++
                    incAccount(key.removePrefix(NEW_STATE_PREFIX), 3)
                }
                key.startsWith(LOGIN_HISTORY_PREFIX) -> loginHistoryCount++
                key.startsWith(VAULT_PREFIX) -> vaultCount++
                key.startsWith(OIDC_PREFIX) -> oidcCount++
                key.startsWith(sessionPrefix) -> sessionCount++
                else -> otherCount++
            }
        }

        val suffix = if (truncated) " (先頭 $maxScanKeys 件まで集計)" else ""
        val typeMap = linkedMapOf(
            "メールヘッダーキャッシュ ($HEADER_PREFIX*)" to "$headerCount 件",
            "ソートインデックス ($SORT_PREFIX*)" to "$sortCount 件",
            "振り分け設定 ($SENDER_RULES_PREFIX*)" to "$sortRulesCount 件",
            "ドメイン情報キャッシュ ($DOMAIN_INFO_PREFIX*)" to "$domainInfoCount 件",
            "AI メール診断キャッシュ ($AI_ANALYSIS_PREFIX*)" to "$aiAnalysisCount 件",
            "新着判定状態 ($NEW_STATE_PREFIX*)" to "$newStateCount 件",
            "ログイン履歴 ($LOGIN_HISTORY_PREFIX*)" to "$loginHistoryCount 件",
            "メールアカウント保管庫 ($VAULT_PREFIX*)" to "$vaultCount 件",
            "OIDC セッション管理 ($OIDC_PREFIX*)" to "$oidcCount 件",
            "セッション ($sessionPrefix*)" to "$sessionCount 件",
            "その他" to "$otherCount 件$suffix"
        )

        val accountMap = linkedMapOf<String, String>()
        if (accountCounts.isEmpty()) {
            accountMap["(該当なし)"] = "アカウント別のキーはまだありません"
        } else {
            for ((account, counts) in accountCounts) {
                accountMap[account] =
                    "ヘッダー ${counts[0]} 件 / ソート ${counts[1]} 件 / ルール ${counts[2]} 件 / 新着状態 ${counts[3]} 件 / AI診断 ${counts[4]} 件"
            }
        }

        return typeMap to accountMap
    }

    private fun extractUserKey(afterPrefix: String, sortedServerIds: List<String>): String {
        val matchedServerId = sortedServerIds.firstOrNull { id ->
            afterPrefix.length > id.length &&
                afterPrefix.startsWith(id, ignoreCase = true) &&
                afterPrefix[id.length] == ':'
        }
        if (matchedServerId != null) {
            val rest = afterPrefix.substring(matchedServerId.length + 1)
            val username = rest.substringBefore(":")
            if (username.isNotEmpty()) {
                return "${afterPrefix.substring(0, matchedServerId.length)}:$username"
            }
        }
        return afterPrefix.substringBefore(":")
    }

    private fun normalizeAccountKey(rawAccount: String): String =
        if (rawAccount.startsWith("default:", ignoreCase = true)) {
            rawAccount.substringAfter(":")
        } else {
            rawAccount
        }

    companion object {
        private val log = LoggerFactory.getLogger(DebugInfoService::class.java)
        internal const val DEFAULT_MAX_SCAN_KEYS = 100_000
        private const val HEADER_PREFIX = "mail:header:v2:"
        private const val SORT_PREFIX = "mail:sort:"
        private const val SENDER_RULES_PREFIX = "mail:sender-rules:"
        private const val DOMAIN_INFO_PREFIX = "domain:info:"
        private const val AI_ANALYSIS_PREFIX = "mail:ai-analysis:"
        private const val NEW_STATE_PREFIX = "mail:newstate:uidnext:"
        private const val LOGIN_HISTORY_PREFIX = "mail:login-history:"
        private const val VAULT_PREFIX = "mail:vault:"
        private const val OIDC_PREFIX = "mail:oidc:"
    }
}
