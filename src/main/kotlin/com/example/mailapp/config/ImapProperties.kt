package com.example.mailapp.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "imap")
class ImapProperties {
    var host: String = "imap.example.com"
    var port: Int = 993
    var isSslEnable: Boolean = true
    var isStarttlsEnable: Boolean = false
    var timeout: Int = 120000
    var fetchSize: Int = 50
    var isDebug: Boolean = true

    /** IMAP デバッグログにメールヘッダーの内容を出力するか（既定: false = 省略） */
    var isDebugLogHeader: Boolean = false

    /** IMAP デバッグログにメール本文の内容を出力するか（既定: false = 省略） */
    var isDebugLogBody: Boolean = false

    var authservId: String = ""
    var dmarcSupportDate: String = ""
    var defaultFolder: String = "INBOX"
    var folderPatterns: FolderPatterns = FolderPatterns()
    var sortWindowSize: Int = 5000

    /** 検索結果のハイブリッドソート上限（超過時は直近ウィンドウのみソートし過去分は逆順バイパス） */
    var searchSortWindowSize: Int = 5000

    /** ユーザー単位の同時 IMAP 接続上限（0 以下で無制限） */
    var maxConnectionsPerUser: Int = 8

    /** サーバー単位の同時 IMAP 接続上限（0 以下で無制限） */
    var maxConnectionsPerServer: Int = 100

    /** 接続枠の取得待機時間（ミリ秒） */
    var connectionAcquireTimeoutMs: Long = 15000

    /** 接続枠の最大保持時間（ミリ秒）。返却漏れの強制回収に使用 */
    var connectionLeaseMaxMs: Long = 900000

    /** SMTP サーバーホスト（未指定時は各サーバーの host にフォールバック） */
    var smtpHost: String = ""

    /** SMTP ポート（465 SSL のみサポート） */
    var smtpPort: Int = 465

    private var _servers: MutableList<ServerConfig> = ArrayList()
    private val oauthServers = java.util.concurrent.ConcurrentHashMap<String, ServerConfig>()

    var servers: List<ServerConfig>
        get() {
            if (_servers.isEmpty()) {
                val def = ServerConfig("default", host, port, isSslEnable, isStarttlsEnable, defaultFolder)
                return listOf(def)
            }
            return _servers
        }
        set(value) {
            _servers = value.toMutableList()
        }

    fun registerOAuthServer(serverId: String, config: ServerConfig) {
        if (serverId.isNotBlank()) {
            oauthServers[serverId.trim().lowercase()] = config
        }
    }

    fun clearOAuthServers() {
        oauthServers.clear()
    }

    var folder: FolderPatterns
        get() = folderPatterns
        set(value) {
            folderPatterns = value
        }

    var folders: FolderPatterns
        get() = folderPatterns
        set(value) {
            folderPatterns = value
        }

    var archiveFolderPatterns: String
        get() = folderPatterns.archivePatterns
        set(value) {
            folderPatterns.archivePatterns = value
        }

    fun getServer(serverId: String?): ServerConfig {
        if (!serverId.isNullOrBlank()) {
            oauthServers[serverId.trim().lowercase()]?.let { return it }
        }
        val list = servers
        if (serverId.isNullOrBlank()) {
            return list[0]
        }
        return list.firstOrNull { serverId.equals(it.id, ignoreCase = true) } ?: list[0]
    }

    fun resolveSmtpHost(server: ServerConfig): String {
        val candidate = server.smtpHost?.takeIf { it.isNotBlank() }
            ?: smtpHost.takeIf { it.isNotBlank() }
            ?: server.host?.takeIf { it.isNotBlank() }
            ?: host
        return candidate.trim()
    }

    fun resolveSmtpPort(server: ServerConfig): Int {
        return server.smtpPort ?: smtpPort
    }

    class ServerConfig constructor(
        var id: String? = null,
        var host: String? = null,
        var port: Int = 993,
        var isSslEnable: Boolean = true,
        var isStarttlsEnable: Boolean = false,
        var defaultFolder: String = "INBOX",
        authservId: String? = "",
        var smtpHost: String? = null,
        var smtpPort: Int? = null,
        var authType: String = "PASSWORD"
    ) {
        var authservId: String = authservId ?: ""
    }

    class FolderPatterns {
        var archivePatterns: String = "Archive,アーカイブ"
    }
}
