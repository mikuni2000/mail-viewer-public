package com.example.mailapp.service

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.ImapProperties
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.Folder
import jakarta.mail.FolderNotFoundException
import jakarta.mail.MessagingException
import jakarta.mail.Store
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.mock.web.MockHttpServletResponse

internal class ImapConnectionFactoryTest {

    @Test
    fun buildUserKeyOmitsDefaultServer() {
        assertEquals("", ImapConnectionFactory.buildUserKey("x", null))
        assertEquals("u", ImapConnectionFactory.buildUserKey(null, "u"))
        assertEquals("u", ImapConnectionFactory.buildUserKey("Default", "u"))
        assertEquals("srv:u", ImapConnectionFactory.buildUserKey("SRV", "u"))
    }

    @Test
    fun wrapExceptionClassifiesAuthFailure() {
        assertInstanceOf(
            MailAuthenticationException::class.java,
            ImapConnectionFactory.wrapException(AuthenticationFailedException("bad"))
        )
        assertInstanceOf(
            MailAuthenticationException::class.java,
            ImapConnectionFactory.wrapException(MessagingException("x", AuthenticationFailedException("bad")))
        )
        val plain = ImapConnectionFactory.wrapException(RuntimeException())
        assertFalse(plain is MailAuthenticationException)
        assertEquals("メール操作エラー", plain.message)
    }

    @Test
    fun withStorePropagatesIllegalArgumentAndWrapsOthers() {
        val f = ImapConnectionFactory(ImapProperties())
        // 空ユーザー名は接続前に MessagingException → MailClientException へ変換される
        assertThrows(MailClientException::class.java) { f.withStore<Unit>(null, "", "pw") { } }
    }

    @Test
    fun withOpenFolderReportsMissingFolderWithoutExtraList() {
        val folder = mock(Folder::class.java)
        val store = mock(Store::class.java)
        `when`(store.getFolder("Gone")).thenReturn(folder)
        doThrow(FolderNotFoundException(folder, "not found")).`when`(folder).open(Folder.READ_WRITE)
        val f = spy(ImapConnectionFactory(ImapProperties()))
        doReturn(store).`when`(f).connect(null, "user", "pw")

        val error = assertThrows(MailClientException::class.java) {
            f.withOpenFolder<Unit>(null, "user", "pw", "Gone", Folder.READ_WRITE, false) { _, _ -> }
        }

        assertEquals("フォルダーが存在しません: Gone", error.message)
        verify(folder, never()).exists()
    }

    @Test
    fun connectRejectsNonSslServer() {
        val props = ImapProperties().apply {
            isSslEnable = false
        }
        val f = ImapConnectionFactory(props)
        val ex = assertThrows(MessagingException::class.java) {
            f.connect(null, "user@example.com", "pw")
        }
        assertTrue(ex.message?.contains("非SSL") == true)
    }

    @Test
    fun buildImapsPropertiesConfiguresXoauth2WhenRequested() {
        val props = ImapProperties()
        val f = ImapConnectionFactory(props)

        val oauthServer = ImapProperties.ServerConfig(
            id = "oauth:google",
            host = "imap.gmail.com",
            port = 993,
            isSslEnable = true,
            authType = "XOAUTH2"
        )
        val oauthProps = f.buildImapsProperties(oauthServer, props)
        assertEquals("true", oauthProps.getProperty("mail.imaps.sasl.enable"))
        assertEquals("XOAUTH2", oauthProps.getProperty("mail.imaps.sasl.mechanisms"))
        assertEquals("XOAUTH2", oauthProps.getProperty("mail.imaps.auth.mechanisms"))
        assertEquals("true", oauthProps.getProperty("mail.imaps.auth.plain.disable"))
        assertEquals("true", oauthProps.getProperty("mail.imaps.auth.login.disable"))

        val passwordServer = ImapProperties.ServerConfig(
            id = "default",
            host = "imap.example.com",
            port = 993,
            isSslEnable = true,
            authType = "PASSWORD"
        )
        val pwProps = f.buildImapsProperties(passwordServer, props)
        assertEquals("false", pwProps.getProperty("mail.imaps.sasl.enable"))
        assertEquals("PLAIN LOGIN", pwProps.getProperty("mail.imaps.auth.mechanisms"))
    }

    @Test
    fun poolMetricsContextWritesResponseHeader() {
        val response = MockHttpServletResponse()
        ImapPoolMetricsContext.start(response)
        try {
            assertNull(ImapPoolMetricsContext.currentStatus())
            ImapPoolMetricsContext.recordHit()
            assertEquals("HIT", ImapPoolMetricsContext.currentStatus())
            assertEquals("HIT", response.getHeader(ImapPoolMetricsContext.HEADER_NAME))

            ImapPoolMetricsContext.recordMiss()
            assertEquals("HIT/MISS", ImapPoolMetricsContext.currentStatus())
            assertEquals("HIT/MISS", response.getHeader(ImapPoolMetricsContext.HEADER_NAME))
        } finally {
            ImapPoolMetricsContext.clear()
        }
        assertNull(ImapPoolMetricsContext.currentStatus())
    }

    @Test
    fun onUserLogoutIsNoOpWhenPoolDisabled() {
        val props = ImapProperties().apply { pool.enabled = false }
        val f = ImapConnectionFactory(props)
        f.onUserLogout(ImapUserLogoutEvent(null, "user@example.com"))
        f.shutdown()
    }

    @Test
    fun safeCloseDoesNotLeakLeaseOnConcurrentBorrow() {
        val props = ImapProperties().apply {
            pool.enabled = true
            maxConnectionsPerUser = 8
        }
        val factory = ImapConnectionFactory(props)
        val store = org.mockito.Mockito.mock(jakarta.mail.Store::class.java)
        org.mockito.Mockito.`when`(store.isConnected).thenReturn(true)

        val limiterField = ImapConnectionFactory::class.java.getDeclaredField("limiter").apply { isAccessible = true }
        val limiter = limiterField.get(factory) as ImapConnectionLimiter

        val poolField = ImapConnectionFactory::class.java.getDeclaredField("pool").apply { isAccessible = true }
        val key = ImapConnectionPool.PoolKey("imap.example.com:993", "u@example.com", ImapConnectionPool.hashCredential("pw"))

        val releaseEnqueued = java.util.concurrent.CountDownLatch(1)
        val borrowCompleted = java.util.concurrent.CountDownLatch(1)
        val slowPool = object : ImapConnectionPool(
            maxIdlePerUser = 2,
            maxTotalIdle = 10,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 600_000,
            startSweeper = false,
            aliveChecker = { true },
            storeCloser = { }
        ) {
            override fun release(entry: PooledEntry, healthy: Boolean) {
                super.release(entry, healthy)
                releaseEnqueued.countDown()
                borrowCompleted.await(5, java.util.concurrent.TimeUnit.SECONDS)
            }
        }
        poolField.set(factory, slowPool)

        val leasesField = ImapConnectionFactory::class.java.getDeclaredField("LEASES").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val leases = leasesField.get(null) as MutableMap<jakarta.mail.Store, ImapConnectionLimiter.Lease>

        val checkoutsField = ImapConnectionFactory::class.java.getDeclaredField("POOLED_CHECKOUTS").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val checkouts = checkoutsField.get(null) as MutableMap<jakarta.mail.Store, Any>
        val checkoutClass = Class.forName("com.example.mailapp.service.ImapConnectionFactory\$Companion\$PooledCheckout")
        val checkoutCtor = checkoutClass.getDeclaredConstructor(ImapConnectionPool::class.java, ImapConnectionPool.PooledEntry::class.java)
            .apply { isAccessible = true }

        // スレッドAが store を保持中
        val leaseA = limiter.acquire("imap.example.com:993", "u@example.com")
        leases[store] = leaseA
        checkouts[store] = checkoutCtor.newInstance(slowPool, slowPool.newEntry(store, key))

        // スレッドAが safeClose(store, true) を開始し、プール返却直後（safeClose完了前）で待機させる
        val threadA = Thread {
            ImapConnectionFactory.safeClose(store, true)
        }
        threadA.start()
        assertTrue(releaseEnqueued.await(5, java.util.concurrent.TimeUnit.SECONDS))

        // スレッドB（メインスレッド）が同じ store を借りて LEASES[store] を上書きする
        val borrowed = slowPool.borrow(key)
        assertTrue(borrowed != null)
        val leaseB = limiter.acquire("imap.example.com:993", "u@example.com")
        leases[store] = leaseB
        checkouts[store] = checkoutCtor.newInstance(slowPool, borrowed!!)
        assertEquals(2, factory.activeLeaseCount())

        // スレッドAを完了させる。スレッドAは自分の leaseA のみを解放し、leaseB は残る
        borrowCompleted.countDown()
        threadA.join(5000)
        assertFalse(threadA.isAlive)
        assertEquals(1, factory.activeLeaseCount())
        assertTrue(leases[store] === leaseB)

        ImapConnectionFactory.safeClose(store, false)
        assertEquals(0, factory.activeLeaseCount())
        factory.shutdown()
    }

    @Test
    fun serviceExceptionEvictsPooledStoreInsteadOfReturningIt() {
        val props = ImapProperties().apply { pool.enabled = true }
        val factory = ImapConnectionFactory(props)
        val store = org.mockito.Mockito.mock(jakarta.mail.Store::class.java)
        org.mockito.Mockito.`when`(store.isConnected).thenReturn(true)

        val poolField = ImapConnectionFactory::class.java.getDeclaredField("pool").apply { isAccessible = true }
        val key = ImapConnectionPool.PoolKey("imap.example.com:993", "u@example.com", ImapConnectionPool.hashCredential("pw"))
        val testPool = ImapConnectionPool(
            maxIdlePerUser = 2,
            maxTotalIdle = 10,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 600_000,
            startSweeper = false,
            aliveChecker = { true },
            storeCloser = { it.close() }
        )
        poolField.set(factory, testPool)

        val checkoutsField = ImapConnectionFactory::class.java.getDeclaredField("POOLED_CHECKOUTS").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val checkouts = checkoutsField.get(null) as MutableMap<jakarta.mail.Store, Any>
        val checkoutClass = Class.forName("com.example.mailapp.service.ImapConnectionFactory\$Companion\$PooledCheckout")
        val checkoutCtor = checkoutClass.getDeclaredConstructor(ImapConnectionPool::class.java, ImapConnectionPool.PooledEntry::class.java)
            .apply { isAccessible = true }
        checkouts[store] = checkoutCtor.newInstance(testPool, testPool.newEntry(store, key))

        val mockFactory = org.mockito.Mockito.mock(ImapConnectionFactory::class.java)
        org.mockito.Mockito.`when`(mockFactory.connect(null, "u@example.com", "pw")).thenReturn(store)
        val folderSupport = org.mockito.Mockito.mock(ImapFolderSupport::class.java)
        org.mockito.Mockito.`when`(folderSupport.listSortedFolders(store)).thenThrow(RuntimeException("connection lost"))

        val service = ImapFolderOperationService(
            mockFactory,
            folderSupport,
            null,
            com.example.mailapp.service.cache.InMemorySortIndexCacheService(java.time.Duration.ofSeconds(60)),
            java.time.Duration.ofDays(1),
            DefaultMailSortRuleService(props),
            null
        )

        assertThrows(MailClientException::class.java) {
            service.fetchFolders(null, "u@example.com", "pw")
        }
        // 例外時はプールに戻らずクローズされる
        assertEquals(0, testPool.totalIdleCount())
        org.mockito.Mockito.verify(store).close()
        factory.shutdown()
    }

    @Test
    fun registerNewConnectionSkipsPoolReturnWhenBackgroundPolling() {
        val props = ImapProperties().apply { pool.enabled = true }
        val factory = ImapConnectionFactory(props)
        val testPool = ImapConnectionPool(
            maxIdlePerUser = 2,
            maxTotalIdle = 10,
            idleTimeoutMs = 30_000,
            maxLifetimeMs = 600_000,
            startSweeper = false,
            aliveChecker = { true },
            storeCloser = { it.close() }
        )
        val key = ImapConnectionPool.PoolKey("imap.example.com:993", "u@example.com", ImapConnectionPool.hashCredential("pw"))

        // background=true の新規接続は safeClose(store, true) してもプールに戻らずクローズされる
        val bgStore = org.mockito.Mockito.mock(jakarta.mail.Store::class.java)
        org.mockito.Mockito.`when`(bgStore.isConnected).thenReturn(true)
        ImapPoolMetricsContext.withSkipPoolReturnOnMiss(true) {
            factory.registerNewConnection(bgStore, testPool, key, testPool.captureGeneration(key), "op", 1L)
        }
        ImapConnectionFactory.safeClose(bgStore, true)
        assertEquals(0, testPool.totalIdleCount())
        org.mockito.Mockito.verify(bgStore).close()

        // background=false の新規接続は safeClose(store, true) 後にプールへ戻る
        val fgStore = org.mockito.Mockito.mock(jakarta.mail.Store::class.java)
        org.mockito.Mockito.`when`(fgStore.isConnected).thenReturn(true)
        ImapPoolMetricsContext.withSkipPoolReturnOnMiss(false) {
            factory.registerNewConnection(fgStore, testPool, key, testPool.captureGeneration(key), "op", 2L)
        }
        ImapConnectionFactory.safeClose(fgStore, true)
        assertEquals(1, testPool.totalIdleCount())
        org.mockito.Mockito.verify(fgStore, org.mockito.Mockito.never()).close()

        testPool.close()
        factory.shutdown()
    }
}
