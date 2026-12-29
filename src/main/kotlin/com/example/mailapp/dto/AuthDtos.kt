package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
@JvmRecord
data class AccountSessionDto(
    val id: String,
    val serverId: String,
    val username: String,
    val authType: String,
    val oauthProvider: String? = null
)

@JvmRecord
data class ImapServerConfigDto(
    val id: String?,
    val host: String?,
    val port: Int,
    val sslEnable: Boolean
)

@JvmRecord
data class OAuthProviderInfoDto(
    val id: String,
    val displayName: String,
    val role: String
)

@JvmRecord
data class AppUserInfoDto(
    val userId: String,
    val providerId: String,
    val displayName: String,
    val email: String?
)

@JvmRecord
data class FolderPatternsDto(
    val archive: String
)

@JsonInclude(JsonInclude.Include.NON_NULL)
@JvmRecord
data class SessionStatusResponseDto(
    val loggedIn: Boolean,
    val username: String? = null,
    val activeAccountId: String? = null,
    val serverId: String? = null,
    val accounts: List<AccountSessionDto> = emptyList(),
    val servers: List<ImapServerConfigDto> = emptyList(),
    val dmarcSupportDate: String = "",
    val archiveFolderPatterns: String = "",
    val folderPatterns: FolderPatternsDto = FolderPatternsDto(""),
    val aiAnalysisEnabled: Boolean = false,
    val oauthProviders: List<OAuthProviderInfoDto> = emptyList(),
    val appLoggedIn: Boolean = false,
    val appUser: AppUserInfoDto? = null
)

@JvmRecord
data class LoginResponseDto(
    val success: Boolean,
    val accountId: String,
    val username: String,
    val serverId: String,
    val accounts: List<AccountSessionDto>
)

@JvmRecord
data class SwitchAccountRequest(
    val accountId: String? = null
)

@JvmRecord
data class SwitchAccountResponseDto(
    val success: Boolean,
    val activeAccountId: String,
    val username: String?,
    val serverId: String?,
    val accounts: List<AccountSessionDto>
)

@JsonInclude(JsonInclude.Include.NON_NULL)
@JvmRecord
data class LogoutAccountResponseDto(
    val success: Boolean,
    val remainingCount: Int,
    val activeAccountId: String? = null,
    val accounts: List<AccountSessionDto>? = null
)

@JsonInclude(JsonInclude.Include.NON_NULL)
@JvmRecord
data class LogoutResponseDto(
    val success: Boolean,
    val logoutRedirectUrl: String? = null
)
