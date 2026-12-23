package com.example.mailapp.dto

import com.example.mailapp.client.MailFolder

data class FolderDto(
    val fullName: String?,
    val name: String?,
    val holdsMessages: Boolean,
    val messageCount: Int?,
    val unreadCount: Int?,
    val uidNext: Long?,
    val role: FolderRole,
    val recentCount: Int? = null
) : MailFolder {
    override fun fullName(): String? = fullName
    override fun name(): String? = name
    override fun holdsMessages(): Boolean = holdsMessages
    override fun messageCount(): Int? = messageCount
    override fun unreadCount(): Int? = unreadCount
    override fun uidNext(): Long? = uidNext
    override fun role(): FolderRole = role

    constructor(fullName: String?, name: String?, holdsMessages: Boolean, role: FolderRole?) : this(
        fullName,
        name,
        holdsMessages,
        null,
        null,
        null,
        role ?: FolderRole.fromFolderName(fullName)
    )

    constructor(fullName: String?, name: String?, holdsMessages: Boolean) : this(
        fullName,
        name,
        holdsMessages,
        null,
        null,
        null,
        FolderRole.fromFolderName(fullName)
    )

    constructor(
        fullName: String?,
        name: String?,
        holdsMessages: Boolean,
        messageCount: Int?,
        unreadCount: Int?
    ) : this(
        fullName,
        name,
        holdsMessages,
        messageCount,
        unreadCount,
        null,
        FolderRole.fromFolderName(fullName)
    )

    constructor(
        fullName: String?,
        name: String?,
        holdsMessages: Boolean,
        messageCount: Int?,
        unreadCount: Int?,
        uidNext: Long?
    ) : this(
        fullName,
        name,
        holdsMessages,
        messageCount,
        unreadCount,
        uidNext,
        FolderRole.fromFolderName(fullName)
    )
}
