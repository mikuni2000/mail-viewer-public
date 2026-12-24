package com.example.mailapp.service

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
    @Autowired(required = false) private val oauthBffService: OAuthBffService? = null
) {

    fun buildDebugInfo(request: HttpServletRequest): com.example.mailapp.dto.DebugInfoResponseDto {
        val sections = mutableListOf<com.example.mailapp.dto.DebugSectionDto>()
        val jstFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z")
            .withZone(ZoneId.of("Asia/Tokyo"))
        val buildTimeStr = buildProperties?.time?.let { instant ->
            jstFormatter.format(instant)
        } ?: "不明"
        sections.add(
            com.example.mailapp.dto.DebugSectionDto(
                id = "build",
                title = "バックエンド ビルド情報",
                entries = linkedMapOf(
                    "バージョン" to (buildProperties?.version ?: "不明"),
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

        if (template == null || !redisEnabled) {
            val newMailStateMode = when {
                newMailStateService == null -> "無効"
                template != null -> "Redis (mail:newstate:*)"
                else -> "インメモリ"
            }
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

                var headerCount = 0
                var sortCount = 0
                var sortRulesCount = 0
                var domainInfoCount = 0
                var aiAnalysisCount = 0
                var newStateCount = 0
                var sessionCount = 0
                var otherCount = 0
                var scannedCount = 0
                var truncated = false
                val maxScanKeys = 10_000

                // アカウント別集計: account -> [header, sort, sortRules, newstate, aiAnalysis]
                val accountCounts = sortedMapOf<String, IntArray>()
                fun incAccount(account: String, idx: Int) {
                    val key = account.ifBlank { "(unknown)" }
                    val arr = accountCounts.getOrPut(key) { IntArray(5) }
                    arr[idx]++
                }

                val sessionPrefix = "$sessionNamespace:"
                val scanOptions = ScanOptions.scanOptions().count(500).build()
                conn.keyCommands().scan(scanOptions).use { cursor ->
                    while (cursor.hasNext()) {
                        if (scannedCount >= maxScanKeys) {
                            truncated = true
                            break
                        }
                        val key = String(cursor.next(), StandardCharsets.UTF_8)
                        scannedCount++
                        when {
                            key.startsWith("mail:header:") -> {
                                headerCount++
                                incAccount(key.removePrefix("mail:header:").substringBefore(":"), 0)
                            }
                            key.startsWith("mail:sort:") -> {
                                sortCount++
                                incAccount(key.removePrefix("mail:sort:").substringBefore(":"), 1)
                            }
                            key.startsWith("mail:sort-rules:") -> {
                                sortRulesCount++
                                incAccount(key.removePrefix("mail:sort-rules:"), 2)
                            }
                            key.startsWith("domain:info:") -> domainInfoCount++
                            key.startsWith("mail:ai-analysis:") -> {
                                aiAnalysisCount++
                                incAccount(key.removePrefix("mail:ai-analysis:").substringBefore(":"), 4)
                            }
                            key.startsWith("mail:newstate:") -> {
                                newStateCount++
                                val afterPrefix = key.removePrefix("mail:newstate:")
                                val afterType = afterPrefix.substringAfter(":", "")
                                val parts = afterType.split(":", limit = 3)
                                val account = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: parts.getOrNull(0) ?: ""
                                incAccount(account, 3)
                            }
                            key.startsWith(sessionPrefix) -> sessionCount++
                            else -> otherCount++
                        }
                    }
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
                    "新着判定状態" to if (newMailStateService != null) "Redis (mail:newstate:*)" else "無効",
                    "保存済みキー数 (dbSize)" to "$dbSize 件",
                    "最終 RDB 保存日時" to lastSaveLabel,
                    "前回保存からの変更数" to if (bgsaveInProgress) "$changesSinceSave 件 (BGSAVE 実行中)" else "$changesSinceSave 件",
                    "メモリ使用量" to usedMemory
                )

                val suffix = if (truncated) " (先頭 $maxScanKeys 件まで集計)" else ""
                val typeMap = linkedMapOf(
                    "メールヘッダーキャッシュ (mail:header:*)" to "$headerCount 件",
                    "ソートインデックス (mail:sort:*)" to "$sortCount 件",
                    "振り分けルール (mail:sort-rules:*)" to "$sortRulesCount 件",
                    "ドメイン情報キャッシュ (domain:info:*)" to "$domainInfoCount 件",
                    "AI メール診断キャッシュ (mail:ai-analysis:*)" to "$aiAnalysisCount 件",
                    "新着判定状態 (mail:newstate:*)" to "$newStateCount 件",
                    "セッション ($sessionPrefix*)" to "$sessionCount 件",
                    "その他" to "$otherCount 件$suffix"
                )

                val accountMap = linkedMapOf<String, String>()
                if (accountCounts.isEmpty()) {
                    accountMap["(該当なし)"] = "アカウント別のキーはまだありません"
                } else {
                    for ((account, counts) in accountCounts) {
                        accountMap[account] = "ヘッダー ${counts[0]} 件 / ソート ${counts[1]} 件 / ルール ${counts[2]} 件 / 新着状態 ${counts[3]} 件 / AI診断 ${counts[4]} 件"
                    }
                }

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

    companion object {
        private val log = LoggerFactory.getLogger(DebugInfoService::class.java)
    }
}
