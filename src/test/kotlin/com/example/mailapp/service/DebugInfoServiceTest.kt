package com.example.mailapp.service

import com.example.mailapp.security.SessionAccountResolver
import jakarta.servlet.http.HttpServletRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.boot.info.BuildProperties
import java.time.Instant
import java.util.Properties

class DebugInfoServiceTest {

    private val service = DebugInfoService(accountResolver = mock(SessionAccountResolver::class.java))

    @Test
    @DisplayName("現行キーは種類別・アカウント別に正しく集計され、旧形式キーはその他になること")
    fun testCollectRedisKeyStatsCurrentAndLegacy() {
        val keys = sequenceOf(
            // 現行形式 (default サーバー)
            "mail:header:v2:user@example.com:INBOX:100:1",
            "mail:header:v2:user@example.com:INBOX:100:2",
            "mail:sort:user@example.com:inbox:date",
            "mail:sender-rules:user@example.com",
            "mail:ai-analysis:user@example.com:0123456789abcdef:1",
            "mail:newstate:uidnext:default:user@example.com",
            "mail:login-history:default:user@example.com",
            // 現行形式 (非 default サーバー・既知サーバーIDあり)
            "mail:header:v2:secondary:alice@example.org:INBOX:200:10",
            "mail:sort:secondary:alice@example.org:inbox:arrival",
            "mail:sender-rules:secondary:alice@example.org",
            "mail:ai-analysis:secondary:alice@example.org:fedcba9876543210:10",
            "mail:newstate:uidnext:secondary:alice@example.org",
            "mail:login-history:secondary:alice@example.org",
            // 現行形式 (非 default サーバー・コロン入り OAuth サーバー ID、複数アカウント)
            "mail:header:v2:oauth:google:bob@gmail.com:INBOX:300:99",
            "mail:sort:oauth:google:bob@gmail.com:inbox:date",
            "mail:sender-rules:oauth:google:bob@gmail.com",
            "mail:newstate:uidnext:oauth:google:bob@gmail.com",
            "mail:ai-analysis:oauth:google:bob@gmail.com:1111222233334444:99",
            "mail:header:v2:oauth:google:carol@gmail.com:INBOX:301:100",
            // default サーバー・ユーザー名に @ なし、フォルダー名に @ あり
            "mail:header:v2:alice:news@example.com:100:1",
            "mail:sort:alice:news@example.com:date",
            // 現行形式 (アカウント別集計なし)
            "domain:info:example.com",
            "mail:vault:keycloak:sub-123",
            "mail:oidc:sid:keycloak:sid-456",
            "mail:login-history:app:keycloak:sub-123",
            "mail:login-history:default:mistyped-password",
            "mail:session:sessions:sess-789",
            // 旧形式・未使用キー -> その他
            "mail:header:user@example.com:INBOX:100:1",
            "mail:sort-rules:user@example.com",
            "mail:newstate:legacy:default:user@example.com",
            "unrelated:key"
        )

        val (typeMap, accountMap) = service.collectRedisKeyStats(
            keys = keys,
            sessionNamespace = "mail:session",
            knownServerIds = setOf("secondary", "oauth:google")
        )

        assertEquals("6 件", typeMap["メールヘッダーキャッシュ (mail:header:v2:*)"])
        assertEquals("4 件", typeMap["ソートインデックス (mail:sort:*)"])
        assertEquals("3 件", typeMap["振り分け設定 (mail:sender-rules:*)"])
        assertEquals("1 件", typeMap["ドメイン情報キャッシュ (domain:info:*)"])
        assertEquals("3 件", typeMap["AI メール診断キャッシュ (mail:ai-analysis:*)"])
        assertEquals("3 件", typeMap["新着判定状態 (mail:newstate:uidnext:*)"])
        assertEquals("4 件", typeMap["ログイン履歴 (mail:login-history:*)"])
        assertEquals("1 件", typeMap["メールアカウント保管庫 (mail:vault:*)"])
        assertEquals("1 件", typeMap["OIDC セッション管理 (mail:oidc:*)"])
        assertEquals("1 件", typeMap["セッション (mail:session:*)"])
        assertEquals("4 件", typeMap["その他"])

        assertEquals(
            "ヘッダー 2 件 / ソート 1 件 / ルール 1 件 / 新着状態 1 件 / AI診断 1 件",
            accountMap["user@example.com"]
        )
        assertEquals(
            "ヘッダー 1 件 / ソート 1 件 / ルール 1 件 / 新着状態 1 件 / AI診断 1 件",
            accountMap["secondary:alice@example.org"]
        )
        assertEquals(
            "ヘッダー 1 件 / ソート 1 件 / ルール 1 件 / 新着状態 1 件 / AI診断 1 件",
            accountMap["oauth:google:bob@gmail.com"]
        )
        assertEquals(
            "ヘッダー 1 件 / ソート 0 件 / ルール 0 件 / 新着状態 0 件 / AI診断 0 件",
            accountMap["oauth:google:carol@gmail.com"]
        )
        assertEquals(
            "ヘッダー 1 件 / ソート 1 件 / ルール 0 件 / 新着状態 0 件 / AI診断 0 件",
            accountMap["alice"]
        )
        assertFalse(accountMap.containsKey("v2"))
        assertFalse(accountMap.containsKey("secondary"))
        assertFalse(accountMap.containsKey("oauth"))
        assertFalse(accountMap.containsKey("oauth:google"))
        assertFalse(accountMap.containsKey("alice:news@example.com"))
        assertFalse(accountMap.containsKey("app:keycloak:sub-123"))
        assertFalse(accountMap.containsKey("mistyped-password"))
    }

    @Test
    @DisplayName("走査上限を超えた場合、その他の末尾に打ち切り件数が付与されること")
    fun testCollectRedisKeyStatsTruncated() {
        val keys = sequenceOf(
            "mail:header:v2:user@example.com:INBOX:1:1",
            "mail:header:v2:user@example.com:INBOX:1:2",
            "mail:sender-rules:user@example.com"
        )

        val (typeMap, _) = service.collectRedisKeyStats(
            keys = keys,
            sessionNamespace = "mail:session",
            maxScanKeys = 2
        )

        assertEquals("2 件", typeMap["メールヘッダーキャッシュ (mail:header:v2:*)"])
        assertEquals("0 件", typeMap["振り分け設定 (mail:sender-rules:*)"])
        assertTrue(typeMap["その他"]!!.contains("先頭 2 件まで集計"))
    }

    @Test
    @DisplayName("ビルド情報にバージョン・コミット・ビルド日時が正しい順序で含まれること")
    fun testBuildInfoSectionWithCommit() {
        val props = Properties().apply {
            setProperty("version", "0.0.1-SNAPSHOT")
            setProperty("commit", "abcdef1")
            setProperty("time", Instant.parse("2027-01-01T12:00:00Z").toEpochMilli().toString())
        }
        val svc = DebugInfoService(
            accountResolver = mock(SessionAccountResolver::class.java),
            buildProperties = BuildProperties(props)
        )

        val response = svc.buildDebugInfo(mock(HttpServletRequest::class.java))
        val buildSection = response.sections.first { it.id == "build" }

        assertEquals(listOf("バージョン", "コミット", "ビルド日時"), buildSection.entries.keys.toList())
        assertEquals("0.0.1-SNAPSHOT", buildSection.entries["バージョン"])
        assertEquals("abcdef1", buildSection.entries["コミット"])
        assertEquals("2027-01-01 21:00:00 JST", buildSection.entries["ビルド日時"])
    }

    @Test
    @DisplayName("BuildProperties が未設定または commit が空・未設定の場合、コミットは不明になること")
    fun testBuildInfoSectionCommitFallbacks() {
        val request = mock(HttpServletRequest::class.java)

        val nullPropsService = DebugInfoService(
            accountResolver = mock(SessionAccountResolver::class.java),
            buildProperties = null
        )
        val nullBuild = nullPropsService.buildDebugInfo(request).sections.first { it.id == "build" }
        assertEquals("不明", nullBuild.entries["バージョン"])
        assertEquals("不明", nullBuild.entries["コミット"])
        assertEquals("不明", nullBuild.entries["ビルド日時"])

        val blankProps = Properties().apply {
            setProperty("version", "0.0.1-SNAPSHOT")
            setProperty("commit", "   ")
        }
        val blankPropsService = DebugInfoService(
            accountResolver = mock(SessionAccountResolver::class.java),
            buildProperties = BuildProperties(blankProps)
        )
        val blankBuild = blankPropsService.buildDebugInfo(request).sections.first { it.id == "build" }
        assertEquals("不明", blankBuild.entries["コミット"])

        val missingProps = Properties().apply {
            setProperty("version", "0.0.1-SNAPSHOT")
        }
        val missingPropsService = DebugInfoService(
            accountResolver = mock(SessionAccountResolver::class.java),
            buildProperties = BuildProperties(missingProps)
        )
        val missingBuild = missingPropsService.buildDebugInfo(request).sections.first { it.id == "build" }
        assertEquals("不明", missingBuild.entries["コミット"])
    }
}
