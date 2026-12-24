package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
@JvmRecord
data class AuthStatusDto(
    val status: String?,      // pass, fail, softfail, neutral, none, temperror, permerror
    val domain: String?,      // ドメイン名 (header.from / smtp.mailfrom / header.d)
    val details: String?,     // 追加情報
    val ip: String?           // 送信元リモートIP (smtp.remote-ip / client-ip)
) {
    constructor(status: String?, domain: String?, details: String?) : this(status, domain, details, null)

    @get:JsonIgnore
    val isPass: Boolean
        get() = "pass".equals(status, ignoreCase = true)

    @get:JsonIgnore
    val isFail: Boolean
        get() = "fail".equals(status, ignoreCase = true) || "softfail".equals(status, ignoreCase = true)
}
