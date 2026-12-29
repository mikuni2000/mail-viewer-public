package com.example.mailapp.service.cache

import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.redis.RedisConnectionFailureException
import org.springframework.data.redis.core.SetOperations
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import java.time.Duration

internal class VaultAndOidcStoreTest {

    @Suppress("UNCHECKED_CAST")
    private fun mockValueOps(template: StringRedisTemplate): ValueOperations<String, String> {
        val ops = mock(ValueOperations::class.java) as ValueOperations<String, String>
        `when`(template.opsForValue()).thenReturn(ops)
        return ops
    }

    @Suppress("UNCHECKED_CAST")
    private fun mockSetOps(template: StringRedisTemplate): SetOperations<String, String> {
        val ops = mock(SetOperations::class.java) as SetOperations<String, String>
        `when`(template.opsForSet()).thenReturn(ops)
        return ops
    }

    @Test
    fun `RedisMailAccountVaultRepository delegates CRUD with mail vault prefix and TTL`() {
        val template = mock(StringRedisTemplate::class.java)
        val values = mockValueOps(template)
        val ttl = Duration.ofDays(30)
        val repo = RedisMailAccountVaultRepository(template, ttl)

        `when`(values.get("mail:vault:keycloak:sub-1")).thenReturn("ENC:v1:blob")

        repo.put("keycloak:sub-1", "ENC:v1:blob")
        assertEquals("ENC:v1:blob", repo.get("keycloak:sub-1"))
        repo.refreshTtl("keycloak:sub-1")
        repo.delete("keycloak:sub-1")

        verify(values).set("mail:vault:keycloak:sub-1", "ENC:v1:blob", ttl)
        verify(template).expire("mail:vault:keycloak:sub-1", ttl)
        verify(template).delete("mail:vault:keycloak:sub-1")
    }

    @Test
    fun `RedisMailAccountVaultRepository omits TTL when duration is zero`() {
        val template = mock(StringRedisTemplate::class.java)
        val values = mockValueOps(template)
        val repo = RedisMailAccountVaultRepository(template, Duration.ZERO)

        repo.put("keycloak:sub-1", "ENC:v1:blob")
        repo.refreshTtl("keycloak:sub-1")

        verify(values).set("mail:vault:keycloak:sub-1", "ENC:v1:blob")
    }

    @Test
    fun `RedisMailAccountVaultRepository degrades safely on Redis failure`() {
        val template = mock(StringRedisTemplate::class.java)
        val values = mockValueOps(template)
        val ttl = Duration.ofDays(30)
        val repo = RedisMailAccountVaultRepository(template, ttl)

        `when`(values.get("mail:vault:keycloak:sub-1")).thenThrow(RedisConnectionFailureException("down"))
        doThrow(RedisConnectionFailureException("down")).`when`(values).set("mail:vault:keycloak:sub-1", "enc", ttl)
        `when`(template.expire("mail:vault:keycloak:sub-1", ttl)).thenThrow(RedisConnectionFailureException("down"))
        `when`(template.delete("mail:vault:keycloak:sub-1")).thenThrow(RedisConnectionFailureException("down"))

        assertNull(repo.get("keycloak:sub-1"))
        assertDoesNotThrow { repo.put("keycloak:sub-1", "enc") }
        assertDoesNotThrow { repo.refreshTtl("keycloak:sub-1") }
        assertDoesNotThrow { repo.delete("keycloak:sub-1") }
    }

    @Test
    fun `InMemoryOidcSessionStore manages mappings and revocations with TTL`() {
        var nowMs = 1_000L
        val ttl = Duration.ofMinutes(5)
        val store = InMemoryOidcSessionStore.withClock { nowMs }

        store.addMapping("mail:oidc:sid:keycloak:s1", "sess-1", ttl)
        nowMs += Duration.ofMinutes(3).toMillis()
        store.addMapping("mail:oidc:sid:keycloak:s1", "sess-2", ttl)

        // 最初の登録から 6 分後でも、2 回目の延長により有効
        nowMs += Duration.ofMinutes(3).toMillis()
        assertEquals(setOf("sess-1", "sess-2"), store.popMappings("mail:oidc:sid:keycloak:s1"))
        assertTrue(store.popMappings("mail:oidc:sid:keycloak:s1").isEmpty())

        // 失効マークの TTL 確認
        store.markRevoked("mail:oidc:revoked:sid:keycloak:s1", 12345L, ttl)
        assertEquals(12345L, store.getRevokedAt("mail:oidc:revoked:sid:keycloak:s1"))
        nowMs += ttl.toMillis() + 1L
        assertNull(store.getRevokedAt("mail:oidc:revoked:sid:keycloak:s1"))

        // 期限切れマッピングは pop 時に空を返す
        store.addMapping("mail:oidc:sid:keycloak:s2", "sess-old", ttl)
        nowMs += ttl.toMillis() + 1L
        assertTrue(store.popMappings("mail:oidc:sid:keycloak:s2").isEmpty())
    }

    @Test
    fun `RedisOidcSessionStore delegates operations with TTL and degrades on failure`() {
        val template = mock(StringRedisTemplate::class.java)
        val setOps = mockSetOps(template)
        val valueOps = mockValueOps(template)
        val ttl = Duration.ofDays(7)
        val store = RedisOidcSessionStore(template)

        `when`(setOps.members("mail:oidc:sid:keycloak:s1")).thenReturn(setOf("sess-1", "sess-2"))
        `when`(valueOps.get("mail:oidc:revoked:sid:keycloak:s1")).thenReturn("99999")

        store.addMapping("mail:oidc:sid:keycloak:s1", "sess-1", ttl)
        assertEquals(setOf("sess-1", "sess-2"), store.popMappings("mail:oidc:sid:keycloak:s1"))
        store.markRevoked("mail:oidc:revoked:sid:keycloak:s1", 99999L, ttl)
        assertEquals(99999L, store.getRevokedAt("mail:oidc:revoked:sid:keycloak:s1"))

        verify(setOps).add("mail:oidc:sid:keycloak:s1", "sess-1")
        verify(template).expire("mail:oidc:sid:keycloak:s1", ttl)
        verify(template).delete("mail:oidc:sid:keycloak:s1")
        verify(valueOps).set("mail:oidc:revoked:sid:keycloak:s1", "99999", ttl)

        // 不正値・Redis 障害時の縮退
        `when`(valueOps.get("mail:oidc:revoked:sid:keycloak:bad")).thenReturn("not-a-number")
        assertNull(store.getRevokedAt("mail:oidc:revoked:sid:keycloak:bad"))

        `when`(setOps.add("mail:oidc:sid:keycloak:err", "sess-err")).thenThrow(RedisConnectionFailureException("down"))
        `when`(setOps.members("mail:oidc:sid:keycloak:err")).thenThrow(RedisConnectionFailureException("down"))
        `when`(valueOps.get("mail:oidc:revoked:sid:keycloak:unknown-err")).thenThrow(RedisConnectionFailureException("down"))
        assertDoesNotThrow { store.addMapping("mail:oidc:sid:keycloak:err", "sess-err", ttl) }
        assertTrue(store.popMappings("mail:oidc:sid:keycloak:err").isEmpty())
        assertNull(store.getRevokedAt("mail:oidc:revoked:sid:keycloak:unknown-err"))
    }

    @Test
    fun `RedisOidcSessionStore retains revocation mark in memory when Redis write fails`() {
        val template = mock(StringRedisTemplate::class.java)
        val valueOps = mockValueOps(template)
        val ttl = Duration.ofDays(7)
        val key = "mail:oidc:revoked:sid:keycloak:fail"
        val store = RedisOidcSessionStore(template)

        doThrow(RedisConnectionFailureException("down")).`when`(valueOps).set(key, "55555", ttl)
        assertDoesNotThrow { store.markRevoked(key, 55555L, ttl) }

        `when`(valueOps.get(key)).thenThrow(RedisConnectionFailureException("down"))
        assertEquals(55555L, store.getRevokedAt(key))

        doReturn(null).`when`(valueOps).get(key)
        assertEquals(55555L, store.getRevokedAt(key))

        doReturn("40000").`when`(valueOps).get(key)
        assertEquals(55555L, store.getRevokedAt(key))
    }

    @Test
    fun `RedisOidcSessionStore returns fetched session IDs even when delete fails in popMappings`() {
        val template = mock(StringRedisTemplate::class.java)
        val setOps = mockSetOps(template)
        val key = "mail:oidc:sid:keycloak:del-fail"
        val store = RedisOidcSessionStore(template)

        `when`(setOps.members(key)).thenReturn(setOf("sess-a", "sess-b"))
        `when`(template.delete(key)).thenThrow(RedisConnectionFailureException("down"))

        assertEquals(setOf("sess-a", "sess-b"), store.popMappings(key))
        verify(template).delete(key)
    }
}
