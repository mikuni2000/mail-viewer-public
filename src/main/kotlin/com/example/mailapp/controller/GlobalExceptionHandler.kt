package com.example.mailapp.controller

import com.example.mailapp.client.MailAuthenticationException
import com.example.mailapp.client.MailBusyException
import com.example.mailapp.client.MailClientException
import com.example.mailapp.service.ai.AiAnalysisException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

/**
 * REST API コントローラー層の共通例外ハンドラー。
 * 各エンドポイントでの重複した try-catch を排除し、HTTPステータスとエラーJSON形式を統一します。
 */
@RestControllerAdvice(assignableTypes = [MailController::class, MailSendController::class])
class GlobalExceptionHandler {

    @ExceptionHandler(IllegalArgumentException::class)
    fun handleIllegalArgument(e: IllegalArgumentException): ResponseEntity<Map<String, Any>> =
        ResponseEntity.status(HttpStatus.BAD_REQUEST)
            .body(mapOf("error" to (e.message ?: "不正なリクエストパラメータです")))

    @ExceptionHandler(IllegalStateException::class)
    fun handleIllegalState(e: IllegalStateException): ResponseEntity<Map<String, Any>> =
        ResponseEntity.status(HttpStatus.CONFLICT)
            .body(mapOf("error" to (e.message ?: "競合エラーが発生しました")))

    @ExceptionHandler(MailAuthenticationException::class)
    fun handleMailAuthentication(e: MailAuthenticationException): ResponseEntity<Map<String, Any>> {
        log.warn("Mail authentication error: {}", e.message)
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(mapOf("error" to "認証に失敗しました。ユーザー名またはパスワードをご確認ください: ${e.message}"))
    }

    @ExceptionHandler(MailBusyException::class)
    fun handleMailBusy(e: MailBusyException): ResponseEntity<Map<String, Any>> {
        log.warn("Mail connection limit reached: {}", e.message)
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .header("Retry-After", "5")
            .body(mapOf("error" to (e.message ?: "接続が混雑しています")))
    }

    @ExceptionHandler(MailClientException::class)
    fun handleMailClientException(e: MailClientException): ResponseEntity<Map<String, Any>> {
        log.error("Mail client operation failed: {}", e.message, e)
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(mapOf("error" to (e.message ?: "メール操作エラーが発生しました")))
    }

    @ExceptionHandler(AiAnalysisException::class)
    fun handleAiAnalysisException(e: AiAnalysisException): ResponseEntity<Map<String, Any>> {
        log.warn("AI analysis error (status={}): {}", e.httpStatus, e.message)
        val status = HttpStatus.resolve(e.httpStatus) ?: HttpStatus.BAD_GATEWAY
        return ResponseEntity.status(status)
            .body(mapOf("error" to (e.message ?: "AI 診断に失敗しました")))
    }

    @ExceptionHandler(NoSuchElementException::class)
    fun handleNoSuchElement(e: NoSuchElementException): ResponseEntity<Map<String, Any>> =
        ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(mapOf("error" to (e.message ?: "対象のリソースが見つかりません")))

    /**
     * 想定外の例外のフォールバック。内部情報を漏らさない汎用メッセージで返し、詳細はログにのみ出力する。
     */
    @ExceptionHandler(RuntimeException::class)
    fun handleUnexpected(e: RuntimeException): ResponseEntity<Map<String, Any>> {
        log.error("Unexpected error in MailController: {}", e.message, e)
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(mapOf("error" to "予期しないエラーが発生しました"))
    }

    companion object {
        private val log = LoggerFactory.getLogger(GlobalExceptionHandler::class.java)
    }
}
