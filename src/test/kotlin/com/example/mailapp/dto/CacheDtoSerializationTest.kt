package com.example.mailapp.dto

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer

internal class CacheDtoSerializationTest {

    private lateinit var objectMapper: ObjectMapper

    @BeforeEach
    fun setUp() {
        objectMapper = ObjectMapper()
    }

    @Test
    @DisplayName("GenericJackson2JsonRedisSerializer: Redis用シリアライザでの直列化・逆直列化検証")
    fun testGenericJackson2JsonRedisSerializer() {
        val serializer = GenericJackson2JsonRedisSerializer(objectMapper)

        val spf = AuthStatusDto("pass", "example.com", "spf=pass smtp.mailfrom=example.com")
        val dkim = AuthStatusDto("pass", "example.com", "dkim=pass header.d=example.com")
        val dmarc = AuthStatusDto("pass", "example.com", "dmarc=pass header.from=example.com")
        val bimi = AuthStatusDto("pass", "example.com", "bimi=pass")
        val authResult = DomainAuthDto(
            true,
            "PASS",
            spf,
            dkim,
            dmarc,
            bimi,
            "mx.example.com",
            "Authentication-Results: mx.example.com; spf=pass; dkim=pass; dmarc=pass"
        )
        val fromHeader = FromHeaderDto(
            "送信者 太郎",
            "taro@example.com",
            "example.com",
            "送信者 太郎 <taro@example.com>"
        )
        val original = CachedHeaderDto(
            12345L,
            "重要なお知らせ (題名)",
            fromHeader,
            "受信者 花子 <hanako@example.com>",
            "CC 課長 <boss@example.com>",
            "BCC 監査 <audit@example.com>",
            "返信先 <support@example.com>",
            "2026/11/08 15:30:00",
            "2026/11/08 15:30:05",
            "2026/11/08 15:30:05",
            true,
            "https://example.com/bimi-logo.svg",
            authResult,
            "Received: from ...\nFrom: 送信者 太郎 <taro@example.com>\nSubject: 重要なお知らせ\n"
        )

        val bytes = serializer.serialize(original)
        assertNotNull(bytes)

        val deserialized = serializer.deserialize(bytes)
        assertNotNull(deserialized)

        // Redis から取り出したオブジェクト (LinkedHashMap または CachedHeaderDto) を変換できるか
        val result: CachedHeaderDto = if (deserialized is CachedHeaderDto) {
            deserialized
        } else {
            objectMapper.convertValue(deserialized, CachedHeaderDto::class.java)
        }
        assertNotNull(result)
        assertEquals(12345L, result.uid)
        assertEquals("重要なお知らせ (題名)", result.subject)
        assertEquals("taro@example.com", result.fromHeader?.address)
    }

    @Test
    @DisplayName("CachedHeaderDto: JSONシリアライズおよびデシリアライズ（相互変換）の検証")
    fun testCachedHeaderDtoSerialization() {
        val spf = AuthStatusDto("pass", "example.com", "spf=pass smtp.mailfrom=example.com")
        val dkim = AuthStatusDto("pass", "example.com", "dkim=pass header.d=example.com")
        val dmarc = AuthStatusDto("pass", "example.com", "dmarc=pass header.from=example.com")
        val bimi = AuthStatusDto("pass", "example.com", "bimi=pass")
        val authResult = DomainAuthDto(
            true,
            "PASS",
            spf,
            dkim,
            dmarc,
            bimi,
            "mx.example.com",
            "Authentication-Results: mx.example.com; spf=pass; dkim=pass; dmarc=pass"
        )

        val fromHeader = FromHeaderDto(
            "送信者 太郎",
            "taro@example.com",
            "example.com",
            "送信者 太郎 <taro@example.com>"
        )

        val original = CachedHeaderDto(
            12345L,
            "重要なお知らせ (題名)",
            fromHeader,
            "受信者 花子 <hanako@example.com>",
            "CC 課長 <boss@example.com>",
            "BCC 監査 <audit@example.com>",
            "返信先 <support@example.com>",
            "2026/11/08 15:30:00",
            "2026/11/08 15:30:05",
            "2026/11/08 15:30:05",
            true,
            "https://example.com/bimi-logo.svg",
            authResult,
            "Received: from ...\nFrom: 送信者 太郎 <taro@example.com>\nSubject: 重要なお知らせ\n"
        )

        // 1. JSON文字列へシリアライズ
        val json = objectMapper.writeValueAsString(original)
        assertNotNull(json)
        assertFalse(json.isBlank())

        // 2. JSON文字列からオブジェクトへデシリアライズ
        val deserialized = objectMapper.readValue(json, CachedHeaderDto::class.java)
        assertNotNull(deserialized)

        // 3. フィールド値の一致検証
        assertEquals(original.uid, deserialized.uid)
        assertEquals(original.subject, deserialized.subject)
        assertEquals(original.to, deserialized.to)
        assertEquals(original.cc, deserialized.cc)
        assertEquals(original.bcc, deserialized.bcc)
        assertEquals(original.replyTo, deserialized.replyTo)
        assertEquals(original.sentDate, deserialized.sentDate)
        assertEquals(original.internalDate, deserialized.internalDate)
        assertEquals(original.receivedDate, deserialized.receivedDate)
        assertEquals(original.hasAttachment, deserialized.hasAttachment)
        assertEquals(original.bimiLogoUrl, deserialized.bimiLogoUrl)
        assertEquals(original.rawAllHeaders(), deserialized.rawAllHeaders())

        // FromHeaderDto の検証
        assertNotNull(deserialized.fromHeader)
        assertEquals(original.fromHeader?.name, deserialized.fromHeader?.name)
        assertEquals(original.fromHeader?.address, deserialized.fromHeader?.address)
        assertEquals(original.fromHeader?.domain, deserialized.fromHeader?.domain)
        assertEquals(original.fromHeader?.raw, deserialized.fromHeader?.raw)

        // DomainAuthDto の検証
        assertNotNull(deserialized.authResult)
        assertEquals(original.authResult?.overallStatus, deserialized.authResult?.overallStatus)
        assertEquals(original.authResult?.authServId, deserialized.authResult?.authServId)
        assertEquals(original.authResult?.isBimiEligible, deserialized.authResult?.isBimiEligible)
        assertEquals(original.authResult?.rawHeader, deserialized.authResult?.rawHeader)

        assertNotNull(deserialized.authResult?.spf)
        assertEquals("pass", deserialized.authResult?.spf?.status)
        assertEquals("example.com", deserialized.authResult?.spf?.domain)

        assertNotNull(deserialized.authResult?.dmarc)
        assertEquals("pass", deserialized.authResult?.dmarc?.status)
        assertEquals("example.com", deserialized.authResult?.dmarc?.domain)
    }

    @Test
    @DisplayName("DomainInfoDto: JSONシリアライズおよびデシリアライズ（相互変換）の検証")
    fun testDomainInfoDtoSerialization() {
        val original = DomainInfoDto(
            "sub.phishing-check.xyz",
            "phishing-check.xyz",
            "2026-10-30T10:00:00Z",
            9L,
            true,
            "Example Registrar Inc.",
            null
        )

        // 1. JSON文字列へシリアライズ
        val json = objectMapper.writeValueAsString(original)
        assertNotNull(json)
        assertFalse(json.isBlank())

        // 2. JSON文字列からオブジェクトへデシリアライズ
        val deserialized = objectMapper.readValue(json, DomainInfoDto::class.java)
        assertNotNull(deserialized)

        // 3. フィールド値の一致検証
        assertEquals(original.domain, deserialized.domain)
        assertEquals(original.registrableDomain, deserialized.registrableDomain)
        assertEquals(original.registrationDate, deserialized.registrationDate)
        assertEquals(original.domainAgeDays, deserialized.domainAgeDays)
        assertEquals(original.isNewlyRegistered, deserialized.isNewlyRegistered)
        assertEquals(original.registrar, deserialized.registrar)
        assertEquals(original.error, deserialized.error)
    }

    @Test
    @DisplayName("DomainInfoDto: エラー情報保持時の相互変換検証")
    fun testDomainInfoDtoWithErrorSerialization() {
        val original = DomainInfoDto(
            "invalid:host",
            "",
            null,
            null,
            false,
            null,
            "無効なドメイン名です"
        )

        val json = objectMapper.writeValueAsString(original)
        val deserialized = objectMapper.readValue(json, DomainInfoDto::class.java)

        assertEquals("invalid:host", deserialized.domain)
        assertEquals("", deserialized.registrableDomain)
        assertNull(deserialized.registrationDate)
        assertNull(deserialized.domainAgeDays)
        assertFalse(deserialized.isNewlyRegistered ?: true)
        assertNull(deserialized.registrar)
        assertEquals("無効なドメイン名です", deserialized.error)
    }
}
