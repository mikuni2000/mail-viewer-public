package com.example.mailapp.controller

import com.example.mailapp.dto.DebugInfoResponseDto
import com.example.mailapp.service.DebugInfoService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * ビルド・セッション・Redis・非機密環境変数の診断情報返却用 REST コントローラー。
 */
@RestController
@RequestMapping("/api/debug")
@Tag(name = "Debug", description = "システム診断・デバッグ情報")
class DebugController(
    private val debugInfoService: DebugInfoService
) {

    /**
     * デバッグ情報表示用（Redis 永続化・キー内訳および application.properties の非機密環境変数を汎用セクション形式で返す）
     */
    @GetMapping("/info")
    fun getDebugInfo(request: HttpServletRequest): ResponseEntity<DebugInfoResponseDto> =
        ResponseEntity.ok(debugInfoService.buildDebugInfo(request))
}
