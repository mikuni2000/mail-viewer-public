package com.example.mailapp.controller

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailBusyException
import com.example.mailapp.client.MailClientException
import com.example.mailapp.dto.ApiErrorResponse
import com.example.mailapp.service.ai.AiAnalysisException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * REST API コントローラー層の共通例外ハンドラー。
 * 各エンドポイントでの重複した try-catch を排除し、HTTPステータスとエラーJSON形式を統一します。
 */
@RestControllerAdvice(basePackages = ["com.example.mailapp.controller"])
class GlobalExceptionHandler {

    @ExceptionHandler(ApiStatusException::class)
    fun handleApiStatus(e: ApiStatusException): ResponseEntity<ApiErrorResponse> {
        // SSE の API でも JSON でエラーを返せるよう、Accept によらず形式を固定する
        val builder = ResponseEntity.status(e.status).contentType(MediaType.APPLICATION_JSON)
        e.headers.forEach { (k, v) -> builder.header(k, v) }
        return builder.body(ApiErrorResponse(e.message))
    }

    @ExceptionHandler(IllegalArgumentException::class)
    fun handleIllegalArgument(e: IllegalArgumentException): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(ApiErrorResponse(e.message ?: "不正なリクエストパラメータです"))

    @ExceptionHandler(IllegalStateException::class)
    fun handleIllegalState(e: IllegalStateException): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(HttpStatus.CONFLICT)
            .body(ApiErrorResponse(e.message ?: "競合エラーが発生しました"))

    @ExceptionHandler(MailAuthenticationException::class)
    fun handleMailAuthentication(e: MailAuthenticationException): ResponseEntity<ApiErrorResponse> {
        log.warn("Mail authentication error: {}", e.message)
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(ApiErrorResponse("認証に失敗しました。ユーザー名またはパスワードをご確認ください: ${e.message}"))
    }

    @ExceptionHandler(MailBusyException::class)
    fun handleMailBusy(e: MailBusyException): ResponseEntity<ApiErrorResponse> {
        log.warn("Mail connection limit reached: {}", e.message)
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .header("Retry-After", "5")
            .body(ApiErrorResponse(e.message ?: "接続が混雑しています"))
    }

    @ExceptionHandler(MailClientException::class)
    fun handleMailClientException(e: MailClientException): ResponseEntity<ApiErrorResponse> {
        log.error("Mail client operation failed: {}", e.message, e)
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(ApiErrorResponse(e.message ?: "メール操作エラーが発生しました"))
    }

    @ExceptionHandler(AiAnalysisException::class)
    fun handleAiAnalysisException(e: AiAnalysisException): ResponseEntity<ApiErrorResponse> {
        log.warn("AI analysis error (status={}): {}", e.httpStatus, e.message)
        val status = HttpStatus.resolve(e.httpStatus) ?: HttpStatus.BAD_GATEWAY
        return ResponseEntity.status(status)
            .body(ApiErrorResponse(e.message ?: "AI 診断に失敗しました"))
    }

    @ExceptionHandler(NoSuchElementException::class)
    fun handleNoSuchElement(e: NoSuchElementException): ResponseEntity<ApiErrorResponse> =
        ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(ApiErrorResponse(e.message ?: "対象のリソースが見つかりません"))

    /**
     * 想定外の例外のフォールバック。内部情報を漏らさない汎用メッセージで返し、詳細はログにのみ出力する。
     */
    @ExceptionHandler(RuntimeException::class)
    fun handleUnexpected(e: RuntimeException): ResponseEntity<ApiErrorResponse> {
        log.error("Unexpected error in controller: {}", e.message, e)
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(ApiErrorResponse("予期しないエラーが発生しました"))
    }

    companion object {
        private val log = LoggerFactory.getLogger(GlobalExceptionHandler::class.java)
    }
}
