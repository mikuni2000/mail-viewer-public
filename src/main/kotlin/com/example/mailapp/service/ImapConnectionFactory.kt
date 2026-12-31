package com.example.mailapp.service

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.ImapProperties
import jakarta.annotation.PreDestroy
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.Folder
import jakarta.mail.FolderNotFoundException
import jakarta.mail.MessagingException
import jakarta.mail.Session
import jakarta.mail.Store
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Properties

/**
 * IMAP Store への接続・クローズ・例外変換、およびフォルダー操作テンプレートを担う基盤クラス。
 * 既定（`imap.pool.enabled=true`）では [ImapConnectionPool] を介して正常終了した接続を再利用し、
 * `false` 指定時は操作ごとに接続してクローズする。
 */
@Component
class ImapConnectionFactory @Autowired constructor(
    val imapProperties: ImapProperties?
) {
    /** Store を受け取って処理するコールバック */
    fun interface StoreCallback<T> {
        @Throws(Exception::class)
        fun apply(store: Store): T
    }

    /** 開いた Folder を受け取って処理するコールバック */
    fun interface FolderCallback<T> {
        @Throws(Exception::class)
        fun apply(store: Store, folder: Folder): T
    }

    // imapProperties が未指定（単体テスト等）の場合は制限なし
    private val limiter: ImapConnectionLimiter = imapProperties?.let { props ->
        ImapConnectionLimiter(
            props.maxConnectionsPerUser,
            props.maxConnectionsPerServer,
            props.connectionAcquireTimeoutMs,
            props.connectionLeaseMaxMs
        )
    } ?: ImapConnectionLimiter(0, 0, 0, 1)

    private val pool: ImapConnectionPool? = imapProperties?.pool?.takeIf { it.enabled }?.let { poolCfg ->
        ImapConnectionPool(
            maxIdlePerUser = poolCfg.maxIdlePerUser,
            maxTotalIdle = poolCfg.maxTotalIdle,
            idleTimeoutMs = poolCfg.idleTimeoutMs,
            maxLifetimeMs = poolCfg.maxLifetimeMs,
            validationTimeoutMs = poolCfg.validationTimeoutMs
        )
    }

    internal fun activeLeaseCount(): Int = limiter.activeCount()

    /**
     * IMAP Store へ接続する（プール有効時はプールから再利用）。
     */
    @Throws(MessagingException::class)
    fun connect(serverId: String?, username: String?, password: String?): Store =
        connect(serverId, username, password, false)

    /**
     * IMAP Store へ接続する（プール有効かつ `bypassPool=false` ならプールから再利用）。
     */
    @Throws(MessagingException::class)
    fun connect(
        serverId: String?,
        username: String?,
        password: String?,
        bypassPool: Boolean
    ): Store {
        if (username.isNullOrBlank()) {
            throw MessagingException("ユーザー名が指定されていません")
        }
        val propsObj = imapProperties ?: throw MessagingException("IMAP設定が初期化されていません")
        val server = propsObj.getServer(serverId)
        if (!server.isSslEnable) {
            throw MessagingException("非SSL接続はサポートされていません。SSL(IMAPS)を有効にしてください")
        }
        val serverKey = "${server.host}:${server.port}"
        val normalizedUser = username.trim().lowercase()
        val activePool = if (!bypassPool) pool else null
        val poolKey = activePool?.let {
            ImapConnectionPool.PoolKey(
                serverKey = serverKey,
                normalizedUsername = normalizedUser,
                credentialHash = ImapConnectionPool.hashCredential(password)
            )
        }

        // 同時接続数の枠を確保（確保できなければ MailBusyException）。枠は safeClose で解放される
        val lease = limiter.acquire(serverKey, normalizedUser)

        if (activePool != null && poolKey != null) {
            val borrowed = try {
                activePool.borrow(poolKey)
            } catch (t: Throwable) {
                lease.release()
                throw t
            }
            if (borrowed != null) {
                ImapPoolMetricsContext.recordHit()
                val op = resolveCallerOperation()
                SESSION_OPERATIONS[borrowed.store] = op
                POOLED_CHECKOUTS[borrowed.store] = PooledCheckout(activePool, borrowed)
                LEASES[borrowed.store] = lease
                log.info(
                    "Reusing pooled IMAP store {}:{} [server:{}] user:{} (pool=HIT, op={})",
                    server.host, server.port, server.id, username, op
                )
                return borrowed.store
            }
        }

        val protocol = "imaps"
        val props = buildImapsProperties(server, propsObj)

        val session = Session.getInstance(props)
        if (propsObj.isDebug) {
            session.debug = true
            session.debugOut = SanitizedMailDebugPrintStream(
                System.out, propsObj.isDebugLogHeader, propsObj.isDebugLogBody
            )
        } else {
            session.debug = false
        }
        val store = session.getStore(protocol)
        val generation = if (activePool != null && poolKey != null) {
            activePool.captureGeneration(poolKey)
        } else {
            null
        }
        try {
            log.info(
                "Connecting IMAP store {}:{} [server:{}] user:{} (pool={})",
                server.host, server.port, server.id, username,
                if (activePool != null) "MISS" else "OFF"
            )
            store.connect(server.host, server.port, username, password)
            val total = totalSessions.incrementAndGet()
            val op = resolveCallerOperation()
            SESSION_OPERATIONS[store] = op
            registerNewConnection(store, activePool, poolKey, generation, op, total)
        } catch (t: Throwable) {
            lease.release()
            throw t
        }
        LEASES[store] = lease
        return store
    }

    @EventListener
    fun onUserLogout(event: ImapUserLogoutEvent) {
        val activePool = pool ?: return
        val username = event.username?.takeIf { it.isNotBlank() } ?: return
        val serverKey = try {
            event.serverId?.let { id ->
                imapProperties?.getServer(id)?.let { "${it.host}:${it.port}" }
            }
        } catch (_: IllegalArgumentException) {
            null
        }
        activePool.evictUser(serverKey, username)
    }

    @PreDestroy
    fun shutdown() {
        pool?.close()
    }

    internal fun registerNewConnection(
        store: Store,
        activePool: ImapConnectionPool?,
        poolKey: ImapConnectionPool.PoolKey?,
        generation: ImapConnectionPool.GenerationSnapshot?,
        op: String,
        total: Long
    ) {
        if (activePool != null && poolKey != null && generation != null) {
            ImapPoolMetricsContext.recordMiss()
            if (ImapPoolMetricsContext.shouldSkipPoolReturnOnMiss()) {
                log.info("IMAP session started (totalSessions={}, pool=MISS-NOCACHE, op={})", total, op)
            } else {
                val entry = activePool.newEntry(store, poolKey, generation)
                POOLED_CHECKOUTS[store] = PooledCheckout(activePool, entry)
                log.info("IMAP session started (totalSessions={}, pool=MISS, op={})", total, op)
            }
        } else {
            log.info("IMAP session started (totalSessions={}, op={})", total, op)
        }
    }

    internal fun buildImapsProperties(
        server: ImapProperties.ServerConfig,
        propsObj: ImapProperties
    ): Properties {
        val protocol = "imaps"
        val props = Properties()
        props["mail.store.protocol"] = protocol
        props["mail.$protocol.host"] = server.host
        props["mail.$protocol.port"] = server.port.toString()
        props["mail.$protocol.ssl.enable"] = "true"
        props["mail.$protocol.starttls.enable"] = "false"
        props["mail.$protocol.timeout"] = propsObj.timeout.toString()
        props["mail.$protocol.connectiontimeout"] = propsObj.timeout.toString()
        props["mail.$protocol.writetimeout"] = propsObj.timeout.toString()
        props["mail.$protocol.fetchsize"] = (propsObj.fetchSize * 2048).toString()
        props["mail.$protocol.partialfetch"] = "false"
        if (server.authType.equals("XOAUTH2", ignoreCase = true)) {
            props["mail.$protocol.sasl.enable"] = "true"
            props["mail.$protocol.sasl.mechanisms"] = "XOAUTH2"
            props["mail.$protocol.auth.mechanisms"] = "XOAUTH2"
            props["mail.$protocol.auth.login.disable"] = "true"
            props["mail.$protocol.auth.plain.disable"] = "true"
            props["mail.$protocol.auth.ntlm.disable"] = "true"
            props["mail.$protocol.auth.cram-md5.disable"] = "true"
        } else {
            // CRAM-MD5 の無効化および安全な認証メカニズム（PLAIN, LOGIN）の明示
            props["mail.$protocol.auth.cram-md5.disable"] = "true"
            props["mail.$protocol.auth.mechanisms"] = "PLAIN LOGIN"
            props["mail.$protocol.sasl.enable"] = "false"
        }
        return props
    }

    /**
     * 接続 → コールバック実行 → 必ずクローズ、を保証するテンプレート。
     * IllegalArgumentException / IllegalStateException はそのまま伝播し、それ以外は MailClientException へ変換する。
     */
    @Throws(MailClientException::class)
    fun <T> withStore(serverId: String?, username: String?, password: String?, callback: StoreCallback<T>): T {
        var store: Store? = null
        var healthy = true
        return try {
            store = connect(serverId, username, password)
            callback.apply(store)
        } catch (e: IllegalArgumentException) {
            healthy = false
            throw e
        } catch (e: IllegalStateException) {
            healthy = false
            throw e
        } catch (e: Exception) {
            healthy = false
            throw wrapException(e)
        } finally {
            safeClose(store, healthy)
        }
    }

    /**
     * 接続 → フォルダーを指定モードでオープン → コールバック実行 → フォルダー・接続を必ずクローズ、を保証するテンプレート。
     * フォルダーが存在しない場合は MessagingException を送出する。
     *
     * @param expungeOnClose フォルダークローズ時に expunge するか
     */
    @Throws(MailClientException::class)
    fun <T> withOpenFolder(
        serverId: String?,
        username: String?,
        password: String?,
        folderName: String,
        mode: Int,
        expungeOnClose: Boolean,
        callback: FolderCallback<T>
    ): T {
        return withStore(serverId, username, password) { store ->
            val folder = store.getFolder(folderName)
            try {
                folder.open(mode)
            } catch (e: FolderNotFoundException) {
                throw MessagingException("フォルダーが存在しません: $folderName", e)
            }
            try {
                callback.apply(store, folder)
            } finally {
                if (folder.isOpen) {
                    folder.close(expungeOnClose)
                }
            }
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(ImapConnectionFactory::class.java)

        private data class PooledCheckout(
            val pool: ImapConnectionPool,
            val entry: ImapConnectionPool.PooledEntry
        )

        /** 接続中の Store と、それに紐づく同時接続数の枠（safeClose で解放） */
        private val LEASES: MutableMap<Store, ImapConnectionLimiter.Lease> =
            Collections.synchronizedMap(IdentityHashMap())

        /** プールから貸出中（または新規作成し返却予定）の Store */
        private val POOLED_CHECKOUTS: MutableMap<Store, PooledCheckout> =
            Collections.synchronizedMap(IdentityHashMap())

        /** アカウント×フォルダー単位の ReadWriteLock（詳細読み取りと MOVE/EXPUNGE の競合防止用） */
        private val FOLDER_LOCKS = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantReadWriteLock>()

        private fun getFolderLock(userKey: String, folderName: String): java.util.concurrent.locks.ReentrantReadWriteLock {
            val key = "${userKey}:${folderName.trim().lowercase()}"
            return FOLDER_LOCKS.computeIfAbsent(key) { java.util.concurrent.locks.ReentrantReadWriteLock(true) }
        }

        fun <T> withFolderReadLock(userKey: String, folderName: String, action: () -> T): T {
            val lock = getFolderLock(userKey, folderName).readLock()
            lock.lock()
            return try {
                action()
            } finally {
                lock.unlock()
            }
        }

        fun <T> withFolderWriteLock(userKey: String, folderName: String, action: () -> T): T {
            val lock = getFolderLock(userKey, folderName).writeLock()
            lock.lock()
            return try {
                action()
            } finally {
                lock.unlock()
            }
        }

        /**
         * サーバーID付きのユーザーキー（キャッシュキー用）を構築する
         */
        fun buildUserKey(serverId: String?, username: String?): String {
            if (username == null) return ""
            if (serverId.isNullOrBlank() || "default".equals(serverId, ignoreCase = true)) {
                return username
            }
            return "${serverId.lowercase()}:$username"
        }

        private val totalSessions = java.util.concurrent.atomic.AtomicLong(0)
        private val SESSION_OPERATIONS: MutableMap<Store, String> =
            Collections.synchronizedMap(IdentityHashMap())

        private fun resolveCallerOperation(): String {
            return StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk { frames ->
                frames
                    .filter { f ->
                        val cls = f.className
                        cls.startsWith("com.example.mailapp.") &&
                            !cls.startsWith("com.example.mailapp.service.ImapConnectionFactory")
                    }
                    .findFirst()
                    .map { f -> "${f.declaringClass.simpleName}.${f.methodName}" }
                    .orElse("unknown")
            }
        }

        /**
         * IMAP Store を安全にクローズ（または健全なプール接続として返却）。
         * `healthy` は呼び出し側で正常完了時のみ `true` を渡すこと。
         */
        fun safeClose(store: Store?, healthy: Boolean) {
            if (store == null) {
                return
            }
            val op = SESSION_OPERATIONS.remove(store) ?: "unknown"
            val checkout = POOLED_CHECKOUTS.remove(store)
            val lease = LEASES.remove(store)
            if (checkout != null) {
                log.info(
                    "IMAP session {} (totalSessions={}, op={})",
                    if (healthy) "returned to pool" else "evicted from pool",
                    totalSessions.get(),
                    op
                )
                try {
                    checkout.pool.release(checkout.entry, healthy)
                } finally {
                    lease?.release()
                }
                return
            }
            log.info("IMAP session closed (totalSessions={}, op={})", totalSessions.get(), op)
            try {
                if (store.isConnected) {
                    store.close()
                }
            } catch (suppressed: Exception) {
                log.debug("Ignored non-fatal exception in safeClose: {}", suppressed.toString())
            } finally {
                lease?.release()
            }
        }

        /**
         * 例外を MailClientException 階層へ変換
         */
        fun wrapException(e: Exception): MailClientException {
            if (e is MailClientException) {
                return e
            }
            if (e is AuthenticationFailedException || e.cause is AuthenticationFailedException) {
                return MailAuthenticationException(e.message ?: "認証に失敗しました", e)
            }
            return MailClientException(e.message ?: "メール操作エラー", e)
        }
    }
}
