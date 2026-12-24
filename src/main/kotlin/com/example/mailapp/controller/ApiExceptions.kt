package com.example.mailapp.controller

import org.springframework.http.HttpStatus

/**
 * HTTP ステータスおよび任意のレスポンスヘッダーを指定してエラー応答を返すための共通例外。
 * [GlobalExceptionHandler] により [com.example.mailapp.dto.ApiErrorResponse] へ変換される。
 */
open class ApiStatusException(
    val status: HttpStatus,
    override val message: String,
    val headers: Map<String, String> = emptyMap()
) : RuntimeException(message)

class UnauthorizedException(
    message: String = "ログインが必要です",
    headers: Map<String, String> = emptyMap()
) : ApiStatusException(HttpStatus.UNAUTHORIZED, message, headers)

class RateLimitExceededException(
    message: String,
    retryAfterSeconds: Long
) : ApiStatusException(
    status = HttpStatus.TOO_MANY_REQUESTS,
    message = message,
    headers = mapOf("Retry-After" to retryAfterSeconds.toString())
)

class ServiceUnavailableException(
    message: String,
    retryAfterSeconds: Long? = null
) : ApiStatusException(
    status = HttpStatus.SERVICE_UNAVAILABLE,
    message = message,
    headers = retryAfterSeconds?.let { mapOf("Retry-After" to it.toString()) } ?: emptyMap()
)

class BadGatewayException(
    message: String
) : ApiStatusException(HttpStatus.BAD_GATEWAY, message)
