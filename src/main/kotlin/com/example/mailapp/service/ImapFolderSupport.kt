package com.example.mailapp.service

import com.example.mailapp.config.ImapProperties
import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Store
import jakarta.mail.UIDFolder
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPStore
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * IMAP フォルダーの特殊用途（RFC 6154 SPECIAL-USE）判定、表示順序ソート、
 * フォルダー名バリデーション、およびフォルダー一覧・通数カウント取得を担うサポートクラス。
 */
@Component
class ImapFolderSupport @Autowired constructor(
    imapProperties: ImapProperties?
) {
    private val imapProperties: ImapProperties = imapProperties ?: ImapProperties()

    /** アカウントごとの、最後に取得したフォルダー一覧の役割（フォルダー名 → 役割） */
    private val listedRoles = ConcurrentHashMap<String, Map<String?, FolderRole>>()

    constructor() : this(ImapProperties())

    /**
     * フォルダー一覧（名称・ロール・メッセージ保持可否）を取得し、表示優先順位でソートして返します。
     */
    @Throws(MessagingException::class)
    fun listSortedFolders(store: Store): List<FolderDto> {
        val list = mutableListOf<FolderDto>()
        val folders = listAllFoldersFromDefault(store)

        var hasInbox = false
        if (folders != null) {
            for (f in folders) {
                try {
                    val fullName = f.fullName
                    val name = f.name
                    val holdsMessages = (f.type and Folder.HOLDS_MESSAGES) != 0
                    if ("INBOX".equals(fullName, ignoreCase = true)) {
                        hasInbox = true
                    }
                    val role = determineFolderRole(f)
                    list.add(FolderDto(fullName, name, holdsMessages, role))
                } catch (e: Exception) {
                    log.warn("Error reading folder info: {}", e.message)
                }
            }
        }

        if (!hasInbox) {
            list.add(0, FolderDto("INBOX", "INBOX", true, FolderRole.INBOX))
        }

        list.sortWith { a, b ->
            val rankA = getFolderOrderRank(a.role)
            val rankB = getFolderOrderRank(b.role)
            if (rankA != rankB) {
                rankA.compareTo(rankB)
            } else {
                (a.fullName ?: "").compareTo(b.fullName ?: "", ignoreCase = true)
            }
        }

        return list
    }

    /**
     * 各フォルダーの総メール通数・未読通数・UIDNEXT を直列取得して返します。
     */
    @Throws(MessagingException::class)
    fun listSortedFolderCounts(store: Store): List<FolderDto> {
        val rawFolders = mutableListOf<Folder>()
        val folders = listAllFoldersFromDefault(store)

        var hasInbox = false
        if (folders != null) {
            for (f in folders) {
                try {
                    if ("INBOX".equals(f.fullName, ignoreCase = true)) {
                        hasInbox = true
                    }
                    rawFolders.add(f)
                } catch (e: Exception) {
                    log.warn("Error reading folder info: {}", e.message)
                }
            }
        }

        if (!hasInbox) {
            try {
                rawFolders.add(0, store.getFolder("INBOX"))
            } catch (e: Exception) {
                log.warn("Failed to get INBOX folder: {}", e.message)
            }
        }

        rawFolders.sortWith { a, b ->
            val rankA = getFolderOrderRank(determineFolderRole(a))
            val rankB = getFolderOrderRank(determineFolderRole(b))
            if (rankA != rankB) {
                rankA.compareTo(rankB)
            } else {
                (a.fullName ?: "").compareTo(b.fullName ?: "", ignoreCase = true)
            }
        }

        val result = ArrayList<FolderDto>(rawFolders.size)
        for (f in rawFolders) {
            try {
                val fullName = f.fullName
                val name = f.name
                val holdsMessages = (f.type and Folder.HOLDS_MESSAGES) != 0
                var messageCount: Int? = null
                var unreadCount: Int? = null
                var uidNext: Long? = null
                var recentCount: Int? = null
                val role = determineFolderRole(f)
                val skipNewMailChecks = NewMailStateService.isExcludedRole(role)
                if (holdsMessages) {
                    try {
                        val total = f.messageCount
                        val unread = f.unreadMessageCount
                        val recent = if (skipNewMailChecks) -1 else f.newMessageCount
                        if (total >= 0) {
                            messageCount = total
                        }
                        if (unread >= 0) {
                            unreadCount = unread
                        }
                        if (recent >= 0) {
                            recentCount = recent
                        }
                        if (!skipNewMailChecks && f is UIDFolder) {
                            try {
                                val next = f.uidNext
                                if (next > 0) {
                                    uidNext = next
                                }
                            } catch (uidEx: Exception) {
                                log.debug("Failed to get UIDNEXT for folder [{}]: {}", fullName, uidEx.message)
                            }
                        }
                    } catch (countEx: Exception) {
                        log.warn("Failed to get message count for folder [{}]: {}", fullName, countEx.message)
                    }
                }
                result.add(FolderDto(fullName, name, holdsMessages, messageCount, unreadCount, uidNext, role, recentCount))
            } catch (e: Exception) {
                log.warn("Error reading folder info during count fetch: {}", e.message)
            }
        }

        return result
    }

    @Throws(MessagingException::class)
    private fun listAllFoldersFromDefault(store: Store): Array<Folder>? {
        val defaultFolder = store.defaultFolder
        var folders: Array<Folder>? = null
        try {
            folders = defaultFolder.list("*")
        } catch (e: Exception) {
            log.warn("defaultFolder.list(\"*\") failed, trying list(\"%\"): {}", e.message)
            try {
                folders = defaultFolder.list("%")
            } catch (ex: Exception) {
                log.warn("defaultFolder.list(\"%\") failed: {}", ex.message)
            }
        }
        return folders
    }

    /**
     * サーバー上から RFC 6154 SPECIAL-USE 属性 (\Trash) を持つごみ箱フォルダーを探索して返します。
     */
    @Throws(MessagingException::class)
    fun findTrashFolder(store: Store): Folder {
        try {
            val defaultFolder = store.defaultFolder
            val allFolders = defaultFolder.list("*")
            if (allFolders != null) {
                for (f in allFolders) {
                    if (f is IMAPFolder) {
                        try {
                            val attrs = f.attributes
                            if (attrs != null) {
                                for (attr in attrs) {
                                    if (attr != null && ("\\Trash".equals(attr.trim(), ignoreCase = true) || "Trash".equals(attr.trim(), ignoreCase = true))) {
                                        return f
                                    }
                                }
                            }
                        } catch (suppressed: Exception) {
                            log.debug("Ignored non-fatal exception in findTrashFolder: {}", suppressed.toString())
                        }
                    }
                }
            }
        } catch (e: MessagingException) {
            throw e
        } catch (suppressed: Exception) {
            log.debug("Ignored non-fatal exception in findTrashFolder: {}", suppressed.toString())
        }

        throw MessagingException("サーバー上にごみ箱フォルダー (RFC 6154 \\Trash 属性) が見つかりません")
    }

    /**
     * フォルダー名の文字種・制御文字・階層区切り文字および長さのバリデーション
     */
    fun validateFolderName(folderName: String?) {
        if (folderName.isNullOrBlank()) {
            throw IllegalArgumentException("フォルダー名を入力してください")
        }
        val trimmed = folderName.trim()
        if (trimmed.length > 100) {
            throw IllegalArgumentException("フォルダー名は100文字以内で入力してください")
        }
        if (INVALID_FOLDER_CHARS.matcher(trimmed).find()) {
            throw IllegalArgumentException("フォルダー名に階層区切り文字（/ や \\）または改行・制御文字を含めることはできません")
        }
        if (checkSystemFolder(trimmed)) {
            throw IllegalArgumentException("システム予約フォルダー名 [$trimmed] は指定できません")
        }
    }

    /**
     * フォルダーの特殊用途（Role）判定。
     * 「予約名判定 ➔ RFC 6154 SPECIAL-USE 属性優先 ➔ フォルダー名フォールバック」の多段階で判定します。
     * 削除・移動の判定にも使うため、結果を使い回さず毎回確認します。表示だけなら [determineFolderRoleForDisplay] を使います。
     */
    fun determineFolderRole(folder: Folder?): FolderRole {
        if (folder == null) {
            return FolderRole.OTHER
        }

        val fullName = folder.fullName
        if ("INBOX".equals(fullName, ignoreCase = true)) {
            return FolderRole.INBOX
        }

        // name は区切り文字が未取得だと LIST を発行する。属性の取得で区切り文字も揃うため、属性を先に読む
        val attributes = if (folder is IMAPFolder) {
            try {
                folder.attributes
            } catch (e: Exception) {
                log.debug("Failed to retrieve IMAP attributes for folder [{}]: {}", fullName, e.message)
                null
            }
        } else {
            null
        }
        val name = folder.name
        if ("INBOX".equals(name, ignoreCase = true)) {
            return FolderRole.INBOX
        }

        for (attr in attributes.orEmpty()) {
            if (attr == null) continue
            val trimmed = attr.trim()
            val attrName = if (trimmed.startsWith("\\")) trimmed.substring(1) else trimmed
            if ("Trash".equals(attrName, ignoreCase = true)) {
                return FolderRole.TRASH
            } else if ("Sent".equals(attrName, ignoreCase = true)) {
                return FolderRole.SENT
            } else if ("Drafts".equals(attrName, ignoreCase = true) || "Draft".equals(attrName, ignoreCase = true)) {
                return FolderRole.DRAFTS
            } else if ("Junk".equals(attrName, ignoreCase = true) || "Spam".equals(attrName, ignoreCase = true)) {
                return FolderRole.JUNK
            } else if ("Archive".equals(attrName, ignoreCase = true)) {
                return FolderRole.ARCHIVE
            }
        }

        return determineFolderRoleByName(if (!fullName.isNullOrBlank()) fullName else name)
    }

    fun rememberListedRoles(userKey: String, folders: List<FolderDto>) {
        listedRoles[userKey] = folders.associate { it.fullName to it.role }
    }

    /**
     * 表示用のロール判定。最後に取得したフォルダー一覧の役割を使い、メールを開くたびの LIST を省く。
     * 一覧にないフォルダーはサーバーに確認する。削除や移動の可否は古い役割に頼れないため、[determineFolderRole] を使うこと。
     */
    fun determineFolderRoleForDisplay(userKey: String?, folder: Folder?): FolderRole =
        userKey?.let { listedRoles[it] }?.get(folder?.fullName) ?: determineFolderRole(folder)

    /**
     * フォルダー名文字列に基づくロール判定（フォールバック）
     * 安全のため、アーカイブおよび INBOX 以外はフォルダー名によるロール判定を行わず OTHER を返します。
     */
    fun determineFolderRoleByName(folderName: String?): FolderRole {
        if (folderName.isNullOrBlank()) {
            return FolderRole.OTHER
        }
        if ("INBOX".equals(folderName.trim(), ignoreCase = true)) {
            return FolderRole.INBOX
        }
        if (isArchiveFolder(folderName)) {
            return FolderRole.ARCHIVE
        }
        return FolderRole.OTHER
    }

    /**
     * FolderRole に基づく表示優先順位ランクを返却
     */
    fun getFolderOrderRank(role: FolderRole?): Int {
        if (role == null) return 500
        return when (role) {
            FolderRole.INBOX -> 100
            FolderRole.ARCHIVE -> 200
            FolderRole.SENT -> 300
            FolderRole.DRAFTS -> 400
            FolderRole.OTHER -> 500
            FolderRole.JUNK -> 600
            FolderRole.TRASH -> 700
        }
    }

    fun isArchiveFolder(folderName: String?): Boolean {
        if (folderName.isNullOrBlank()) return false
        val patterns = imapProperties.folderPatterns.archivePatterns
        return matchesPatterns(folderName, patterns)
    }

    fun checkSystemFolder(folderName: String?): Boolean {
        return determineFolderRoleByName(folderName).isSystem()
    }

    companion object {
        /**
         * 指定したメールだけを完全に削除する。
         * フォルダー全体の EXPUNGE は、他のメールソフトで削除マークを付けただけのメールまで消すため、UID EXPUNGE を使う。
         */
        @Throws(MessagingException::class)
        fun deletePermanently(store: Store, folder: Folder, messages: Array<Message>) {
            val canExpungeByUid = folder is IMAPFolder && store is IMAPStore && store.hasCapability("UIDPLUS")
            if (!canExpungeByUid && folder.deletedMessageCount != 0) {
                throw MessagingException(
                    "同じフォルダーに削除マークの付いた他のメールがあり、サーバーが個別の削除に対応していないため中止しました"
                )
            }
            folder.setFlags(messages, Flags(Flags.Flag.DELETED), true)
            if (canExpungeByUid) {
                folder.expunge(messages)
            } else {
                folder.expunge()
            }
        }

        private val log = LoggerFactory.getLogger(ImapFolderSupport::class.java)

        val INVALID_FOLDER_CHARS: Pattern = Pattern.compile("[/\\\\\\r\\n\\t\\x00-\\x1f\\x7f]")

        fun matchesPatterns(folderName: String?, patterns: String?): Boolean {
            if (folderName.isNullOrBlank() || patterns.isNullOrBlank()) return false
            val lower = folderName.trim().lowercase()
            val parts = patterns.split(",")
            for (p in parts) {
                val target = p.trim()
                if (target.isNotEmpty()) {
                    if (lower.contains(target.lowercase()) || folderName.contains(target)) {
                        return true
                    }
                }
            }
            return false
        }
    }
}
