package com.example.mailapp.service

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailClientException
import com.example.mailapp.config.ImapProperties
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.Folder
import jakarta.mail.MessagingException
import jakarta.mail.Session
import jakarta.mail.Store
import org.slf4j.LoggerFactory
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Properties

/**
 * IMAP Store への接続・クローズ・例外変換、およびフォルダー操作テンプレートを担う基盤クラス。
 * 完全ステートレス設計: 操作ごとに接続し、必ず finally でクローズする。
 */
class ImapConnectionFactory(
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
    private val limiter: ImapConnectionLimiter = if (imapProperties != null) {
        ImapConnectionLimiter(
            imapProperties.maxConnectionsPerUser,
            imapProperties.maxConnectionsPerServer,
            imapProperties.connectionAcquireTimeoutMs,
            imapProperties.connectionLeaseMaxMs
        )
    } else {
        ImapConnectionLimiter(0, 0, 0, 1)
    }

    /**
     * IMAP Store へオンデマンドに接続
     */
    @Throws(MessagingException::class)
    fun connect(serverId: String?, username: String?, password: String?): Store {
        if (username.isNullOrBlank()) {
            throw MessagingException("ユーザー名が指定されていません")
        }
        val propsObj = imapProperties ?: throw MessagingException("IMAP設定が初期化されていません")
        val server = propsObj.getServer(serverId)
        if (!server.isSslEnable) {
            throw MessagingException("非SSL接続はサポートされていません。SSL(IMAPS)を有効にしてください")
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
        // 同時接続数の枠を確保（確保できなければ MailBusyException）。枠は safeClose で解放される
        val lease = limiter.acquire(
            "${server.host}:${server.port}",
            username.trim().lowercase()
        )
        try {
            log.info(
                "Connecting stateless IMAP store {}:{} [server:{}] user:{}",
                server.host, server.port, server.id, username
            )
            store.connect(server.host, server.port, username, password)
            val total = totalSessions.incrementAndGet()
            val op = resolveCallerOperation()
            SESSION_OPERATIONS[store] = op
            log.info("IMAP session started (totalSessions={}, op={})", total, op)
        } catch (t: Throwable) {
            lease.release()
            throw t
        }
        LEASES[store] = lease
        return store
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
        return try {
            store = connect(serverId, username, password)
            callback.apply(store)
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw wrapException(e)
        } finally {
            safeClose(store)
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
            if (!folder.exists()) {
                throw MessagingException("フォルダーが存在しません: $folderName")
            }
            folder.open(mode)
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

        /** 接続中の Store と、それに紐づく同時接続数の枠（safeClose で解放） */
        private val LEASES: MutableMap<Store, ImapConnectionLimiter.Lease> =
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
         * IMAP Store を安全にクローズ
         */
        fun safeClose(store: Store?) {
            if (store == null) {
                return
            }
            val op = SESSION_OPERATIONS.remove(store) ?: "unknown"
            log.info("IMAP session closed (totalSessions={}, op={})", totalSessions.get(), op)
            try {
                if (store.isConnected) {
                    store.close()
                }
            } catch (suppressed: Exception) {
                log.debug("Ignored non-fatal exception in safeClose: {}", suppressed.toString())
            } finally {
                val lease = LEASES.remove(store)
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
