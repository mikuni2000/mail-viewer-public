package com.example.mailapp.service

import com.example.mailapp.dto.DomainInfoDto
import com.example.mailapp.service.cache.DomainInfoCacheService
import com.example.mailapp.service.cache.InMemoryDomainInfoCacheService
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.json.JsonMapper
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlin.math.max

@Service
class RdapService(
    private val objectMapper: ObjectMapper,
    private val domainInfoCacheService: DomainInfoCacheService,
    private val httpClient: HttpClient,
    cacheTtl: Duration?
) {
    val cacheTtl: Duration = cacheTtl ?: DEFAULT_CACHE_TTL
    private val concurrencySemaphore = Semaphore(10)

    constructor() : this(JsonMapper.builder().findAndAddModules().build(), InMemoryDomainInfoCacheService())

    constructor(objectMapper: ObjectMapper) : this(objectMapper, InMemoryDomainInfoCacheService())

    constructor(objectMapper: ObjectMapper, domainInfoCacheService: DomainInfoCacheService) : this(
        objectMapper,
        domainInfoCacheService,
        DEFAULT_CACHE_TTL
    )

    @Autowired
    constructor(
        objectMapper: ObjectMapper,
        domainInfoCacheService: DomainInfoCacheService,
        @Value("\${cache.domain.ttl:6h}") cacheTtl: Duration?
    ) : this(
        objectMapper,
        domainInfoCacheService,
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(4))
            .build(),
        cacheTtl
    )

    @PreDestroy
    fun destroy() {
        httpClient.close()
    }

    /**
     * 指定されたドメイン（またはホスト名）の登録情報を RDAP または WHOIS で問い合わせる
     */
    fun lookupDomain(hostname: String?): DomainInfoDto {
        if (hostname.isNullOrBlank()) {
            return DomainInfoDto("", "", null, null, false, null, "ドメイン名が指定されていません")
        }

        var rawHost = hostname.trim().lowercase()
        val colon = rawHost.indexOf(':')
        if (colon >= 0) rawHost = rawHost.substring(0, colon)

        // SSRF対策: IPアドレス、IPv6、ローカルホスト、予約ドメインの判定・遮断
        if (isBlockedOrLocalHost(rawHost)) {
            return DomainInfoDto(hostname, rawHost, null, null, false, null, "IPアドレスまたはローカルアドレスです")
        }

        val registrableDomain = getRegistrableDomain(rawHost)
        if (registrableDomain.isBlank() ||
            registrableDomain.length > 253 ||
            !SAFE_DOMAIN_PATTERN.matcher(registrableDomain).matches()
        ) {
            return DomainInfoDto(hostname, "", null, null, false, null, "無効なドメイン名です")
        }

        // キャッシュ確認（同一親ドメインに対する重複クエリ・DoSを抑止）
        val cached = domainInfoCacheService.get(registrableDomain)
        if (cached != null) {
            // 失敗の結果は、開くたびに残り続けないよう有効期限を延長しない
            if (cached.error == null) {
                domainInfoCacheService.get(registrableDomain, cacheTtl)
            }
            return DomainInfoDto(
                hostname,
                cached.registrableDomain,
                cached.registrationDate,
                cached.domainAgeDays,
                cached.isNewlyRegistered,
                cached.registrar,
                cached.error
            )
        }

        // DoS対策: 外部接続並行数制限（最大10並行、最大3秒待機）
        var acquired = false
        try {
            acquired = concurrencySemaphore.tryAcquire(3, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        if (!acquired) {
            return DomainInfoDto(hostname, registrableDomain, null, null, false, null, "照会リクエストが混雑しています。しばらくしてから再試行してください")
        }

        val result: DomainInfoDto = try {
            // 日本の .jp ドメインは RDAP ではなく JPRS WHOIS (whois.jprs.jp:43) を利用
            if (registrableDomain.endsWith(".jp")) {
                queryJprsWhois(hostname, registrableDomain)
            } else {
                queryRdap(hostname, registrableDomain)
            }
        } finally {
            concurrencySemaphore.release()
        }

        val ttl = if (result.error == null) cacheTtl else FAILURE_CACHE_TTL
        domainInfoCacheService.put(registrableDomain, result, ttl)
        return result
    }

    /**
     * ICANN RDAP クエリを実行
     */
    fun queryRdap(hostname: String, registrableDomain: String): DomainInfoDto {
        return try {
            val request = HttpRequest.newBuilder()
                .uri(URI.create("https://rdap.org/domain/$registrableDomain"))
                .timeout(Duration.ofSeconds(6))
                .header("Accept", "application/rdap+json, application/json")
                .header("User-Agent", "MailViewer/1.0 (RDAP-Client)")
                .GET()
                .build()

            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofString())

            when (response.statusCode()) {
                200 -> parseRdapResponse(hostname, registrableDomain, response.body())
                404 -> {
                    log.info("RDAP 404 Not Found for domain: {}", registrableDomain)
                    DomainInfoDto(hostname, registrableDomain, null, null, false, null, "RDAPにドメイン登録情報がありません (404)")
                }
                else -> {
                    log.warn("RDAP query failed with status {}: {}", response.statusCode(), registrableDomain)
                    DomainInfoDto(hostname, registrableDomain, null, null, false, null, "RDAPサーバー応答エラー (HTTP ${response.statusCode()})")
                }
            }
        } catch (e: Exception) {
            log.error("Failed to query RDAP for domain {}: {}", registrableDomain, e.message)
            DomainInfoDto(hostname, registrableDomain, null, null, false, null, "RDAP問い合わせに失敗しました: ${e.message}")
        }
    }

    /**
     * JPRS WHOIS (whois.jprs.jp:43) を問い合わせ
     */
    fun queryJprsWhois(hostname: String, registrableDomain: String): DomainInfoDto {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("whois.jprs.jp", 43), 4000)
                socket.soTimeout = 4000

                val out = socket.getOutputStream()
                // JPRS では /e を付与して英語出力を要求
                out.write("$registrableDomain/e\r\n".toByteArray(StandardCharsets.US_ASCII))
                out.flush()

                val sb = StringBuilder()
                BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        sb.append(line).append("\n")
                    }
                }

                parseJprsWhoisResponse(hostname, registrableDomain, sb.toString())
            }
        } catch (e: Exception) {
            log.error("Failed to query JPRS WHOIS for domain {}: {}", registrableDomain, e.message)
            DomainInfoDto(hostname, registrableDomain, null, null, false, null, "JPRS WHOIS問い合わせに失敗しました: ${e.message}")
        }
    }

    /**
     * JPRS WHOIS レスポンスをパース
     */
    fun parseJprsWhoisResponse(hostname: String, registrableDomain: String, responseText: String): DomainInfoDto {
        var regDateStr: String? = null
        var orgName: String? = null

        val lines = responseText.split("\n")
        for (rawLine in lines) {
            val line = rawLine.trim()
            // [Registered Date] 2002/11/21 (属性型JP)
            // [Created on] 2001/02/02 (汎用JP)
            if (line.startsWith("[Registered Date]") || line.startsWith("[Created on]")) {
                val idx = line.indexOf(']')
                if (idx >= 0 && idx + 1 < line.length) {
                    regDateStr = line.substring(idx + 1).trim()
                }
            } else if (line.startsWith("g. [Organization]") || line.startsWith("[Organization]")) {
                val idx = line.indexOf(']')
                if (idx >= 0 && idx + 1 < line.length) {
                    orgName = line.substring(idx + 1).trim()
                }
            } else if (line.startsWith("[Registrant]")) {
                val idx = line.indexOf(']')
                if (idx >= 0 && idx + 1 < line.length && orgName == null) {
                    orgName = line.substring(idx + 1).trim()
                }
            }
        }

        if (regDateStr != null && regDateStr.matches(Regex("^\\d{4}/\\d{2}/\\d{2}$"))) {
            try {
                val ld = LocalDate.parse(regDateStr, DateTimeFormatter.ofPattern("uuuu/MM/dd"))
                val instant = ld.atStartOfDay(ZoneOffset.UTC).toInstant()
                val days = max(0L, ChronoUnit.DAYS.between(instant, Instant.now()))
                val isNewlyRegistered = days <= 30
                val formattedDate = ld.format(DateTimeFormatter.ISO_LOCAL_DATE)

                return DomainInfoDto(
                    hostname,
                    registrableDomain,
                    formattedDate,
                    days,
                    isNewlyRegistered,
                    orgName ?: "JPRS",
                    null
                )
            } catch (e: Exception) {
                log.warn("Failed to parse JPRS date {}: {}", regDateStr, e.message)
            }
        }

        return DomainInfoDto(hostname, registrableDomain, null, null, false, orgName, "JPRS WHOISにドメイン登録日情報がありません")
    }

    /**
     * RDAP の JSON レスポンスを解析して DomainInfoDto を作成
     */
    fun parseRdapResponse(hostname: String, registrableDomain: String, jsonBody: String): DomainInfoDto {
        return try {
            val root = objectMapper.readTree(jsonBody)

            var registrationDateStr: String? = null
            var registrationInstant: Instant? = null

            // 1. events 配列を走査
            val events = root.path("events")
            if (events.isArray) {
                for (event in events) {
                    val action = event.path("eventAction").asString("")
                    if ("registration".equals(action, ignoreCase = true) || "created".equals(action, ignoreCase = true)) {
                        val dateStr = event.path("eventDate").asString(null)
                        val inst = parseIsoDate(dateStr)
                        if (inst != null) {
                            registrationInstant = inst
                            registrationDateStr = dateStr
                            break
                        }
                    }
                }
            }

            // 2. entities から registrar（レジストラ名）を抽出
            var registrarName: String? = null
            val entities = root.path("entities")
            if (entities.isArray) {
                for (entity in entities) {
                    val roles = entity.path("roles")
                    var isRegistrar = false
                    if (roles.isArray) {
                        for (role in roles) {
                            if ("registrar".equals(role.asString(), ignoreCase = true)) {
                                isRegistrar = true
                                break
                            }
                        }
                    }
                    if (isRegistrar) {
                        // vcardArray から名前を取得
                        val vcard = entity.path("vcardArray")
                        if (vcard.isArray && vcard.size() >= 2 && vcard.get(1).isArray) {
                            for (prop in vcard.get(1)) {
                                if (prop.isArray && prop.size() >= 4 && "fn".equals(prop.get(0).asString(), ignoreCase = true)) {
                                    registrarName = prop.get(3).asString(null)
                                    break
                                }
                            }
                        }
                        if (registrarName == null) {
                            registrarName = entity.path("handle").asString(null)
                        }
                        break
                    }
                }
            }

            var ageDays: Long? = null
            var isNewlyRegistered = false
            if (registrationInstant != null) {
                val days = ChronoUnit.DAYS.between(registrationInstant, Instant.now())
                ageDays = max(0L, days)
                isNewlyRegistered = ageDays <= 30
            }

            DomainInfoDto(
                hostname,
                registrableDomain,
                registrationDateStr,
                ageDays,
                isNewlyRegistered,
                registrarName,
                null
            )
        } catch (e: Exception) {
            log.error("Failed to parse RDAP response: {}", e.message, e)
            DomainInfoDto(hostname, registrableDomain, null, null, false, null, "RDAP解析エラー: ${e.message}")
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(RdapService::class.java)

        private val SAFE_DOMAIN_PATTERN = Pattern.compile("^[a-z0-9-]+(\\.[a-z0-9-]+)+$")

        val DEFAULT_CACHE_TTL: Duration = Duration.ofHours(6)

        /** 照会先の一時的な障害から早めに回復しつつ、障害中に毎回タイムアウトを待たないための短い有効期限 */
        val FAILURE_CACHE_TTL: Duration = Duration.ofMinutes(10)

        private val TWO_LEVEL_TLDS = setOf(
            "co.jp", "ne.jp", "or.jp", "ac.jp", "go.jp", "ed.jp", "gr.jp", "lg.jp", "ad.jp",
            "co.uk", "org.uk", "me.uk", "ltd.uk", "plc.uk", "net.uk", "ac.uk", "gov.uk",
            "com.au", "net.au", "org.au", "edu.au", "gov.au",
            "co.nz", "net.nz", "org.nz", "ac.nz", "govt.nz",
            "com.tw", "org.tw", "idv.tw", "net.tw", "edu.tw", "gov.tw",
            "com.sg", "edu.sg", "gov.sg", "net.sg", "org.sg",
            "com.hk", "edu.hk", "gov.hk", "net.hk", "org.hk",
            "com.br", "net.br", "org.br", "gov.br",
            "co.kr", "ne.kr", "or.kr", "re.kr", "go.kr", "ac.kr",
            "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn",
            "co.in", "net.in", "org.in", "gov.in", "ac.in",
            "co.id", "or.id", "go.id", "ac.id", "co.th", "or.th", "go.th", "ac.th",
            "com.my", "net.my", "org.my", "gov.my", "com.ph", "org.ph", "gov.ph",
            "com.vn", "net.vn", "org.vn", "gov.vn", "com.tr", "org.tr", "gov.tr",
            "com.mx", "org.mx", "gob.mx", "com.ar", "org.ar", "gob.ar",
            "co.za", "org.za", "gov.za", "co.il", "org.il", "ac.il", "gov.il",
            // 都道府県型JPドメイン
            "hokkaido.jp", "aomori.jp", "iwate.jp", "miyagi.jp", "akita.jp", "yamagata.jp", "fukushima.jp", "ibaraki.jp",
            "tochigi.jp", "gunma.jp", "saitama.jp", "chiba.jp", "tokyo.jp", "kanagawa.jp", "niigata.jp", "toyama.jp",
            "ishikawa.jp", "fukui.jp", "yamanashi.jp", "nagano.jp", "gifu.jp", "shizuoka.jp", "aichi.jp", "mie.jp",
            "shiga.jp", "kyoto.jp", "osaka.jp", "hyogo.jp", "nara.jp", "wakayama.jp", "tottori.jp", "shimane.jp",
            "okayama.jp", "hiroshima.jp", "yamaguchi.jp", "tokushima.jp", "kagawa.jp", "ehime.jp", "kochi.jp", "fukuoka.jp",
            "saga.jp", "nagasaki.jp", "kumamoto.jp", "oita.jp", "miyazaki.jp", "kagoshima.jp", "okinawa.jp",
        )

        // 地方公共団体ドメイン (.lg.jp) や地域型JPドメインの組織種別ラベル
        private val JP_LOCAL_GOV_LABELS = setOf(
            "metro", "pref", "city", "town", "vill", "union"
        )

        // SSRF対策: 遮断対象の予約ドメイン・ローカルサフィックス
        private val BLOCKED_DOMAIN_SUFFIXES = setOf(
            ".local", ".localhost", ".internal", ".lan", ".home", ".corp", ".test", ".invalid", ".arpa"
        )

        private fun isBlockedOrLocalHost(host: String?): Boolean {
            if (host.isNullOrBlank()) return true
            val lower = host.trim().lowercase()
            if (lower == "localhost" || lower.startsWith("127.") || lower == "::1" || lower == "[::1]") {
                return true
            }
            // IPv6 (コロンを含む、または角括弧で囲まれている場合)
            if (lower.contains(":") || lower.startsWith("[") || lower.endsWith("]")) {
                return true
            }
            // IPv4 (数字とドットのみで構成される場合)
            if (lower.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) {
                return true
            }
            // 予約・ローカルサフィックス
            for (suffix in BLOCKED_DOMAIN_SUFFIXES) {
                if (lower.endsWith(suffix) || lower == suffix.substring(1)) {
                    return true
                }
            }
            return false
        }

        /**
         * ホスト名から親ドメイン（登録可能ドメイン / eTLD+1）を抽出
         */
        fun getRegistrableDomain(hostname: String?): String {
            if (hostname.isNullOrBlank()) return ""
            var host = hostname.trim().lowercase()
            val colon = host.indexOf(':')
            if (colon >= 0) host = host.substring(0, colon)
            if (host.endsWith(".")) host = host.substring(0, host.length - 1)
            if (host.startsWith("www.")) host = host.substring(4)

            val parts = host.split(".")
            if (parts.size <= 2) return host

            val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
            if ("lg.jp" == lastTwo && parts.size >= 4 && JP_LOCAL_GOV_LABELS.contains(parts[parts.size - 4])) {
                return "${parts[parts.size - 4]}.${parts[parts.size - 3]}.$lastTwo"
            }
            if (TWO_LEVEL_TLDS.contains(lastTwo) && parts.size >= 3) {
                return "${parts[parts.size - 3]}.$lastTwo"
            }
            if ("jp" == parts[parts.size - 1] && parts.size >= 3 && JP_LOCAL_GOV_LABELS.contains(parts[parts.size - 3])) {
                return "${parts[parts.size - 3]}.$lastTwo"
            }
            return lastTwo
        }

        private fun parseIsoDate(dateStr: String?): Instant? {
            if (dateStr.isNullOrBlank()) return null
            return try {
                OffsetDateTime.parse(dateStr).toInstant()
            } catch (ignored1: Exception) {
                try {
                    Instant.parse(dateStr)
                } catch (ignored2: Exception) {
                    try {
                        LocalDate.parse(dateStr).atStartOfDay(ZoneOffset.UTC).toInstant()
                    } catch (ignored3: Exception) {
                        null
                    }
                }
            }
        }
    }
}
