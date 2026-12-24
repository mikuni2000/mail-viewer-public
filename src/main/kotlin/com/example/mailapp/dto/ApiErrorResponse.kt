package com.example.mailapp.dto

/**
 * REST API 共通エラーレスポンス DTO。
 */
@JvmRecord
data class ApiErrorResponse(
    val error: String
)
