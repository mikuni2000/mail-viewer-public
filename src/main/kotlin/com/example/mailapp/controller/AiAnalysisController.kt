package com.example.mailapp.controller

import com.example.mailapp.dto.AiMailAnalysisResponse
import com.example.mailapp.dto.AiPromptPreviewDto
import com.example.mailapp.security.CurrentMailAccount
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.ai.MailAiAnalysisService
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * メール AI 診断およびプロンプトプレビュー用 REST コントローラー。
 */
@RestController
@RequestMapping("/api/messages")
@Tag(name = "AiAnalysis", description = "メール AI 診断・プロンプトプレビュー")
class AiAnalysisController(
    private val mailAiAnalysisServiceProvider: ObjectProvider<MailAiAnalysisService>
) {

    /**
     * メール AI 診断実行 (UID & folder 指定、キャッシュ優先、refresh=true で強制再診断)
     */
    @PostMapping("/{uid}/ai-analysis")
    fun analyzeEmailWithAi(
        @PathVariable uid: Long,
        @RequestParam(required = false) folder: String?,
        @RequestParam(defaultValue = "false") refresh: Boolean,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<AiMailAnalysisResponse> {
        val targetFolder = requireFolder(folder)
        val service = mailAiAnalysisServiceProvider.ifAvailable
            ?: throw ServiceUnavailableException("AI 診断サービスが利用できません")
        return ResponseEntity.ok(service.analyzeMessage(auth, targetFolder, uid, refresh))
    }

    /**
     * メール AI 診断プロンプトプレビュー取得 (課金なし)
     */
    @GetMapping("/{uid}/ai-analysis/prompt")
    fun getAiAnalysisPromptPreview(
        @PathVariable uid: Long,
        @RequestParam(required = false) folder: String?,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<AiPromptPreviewDto> {
        val targetFolder = requireFolder(folder)
        val service = mailAiAnalysisServiceProvider.ifAvailable
            ?: throw ServiceUnavailableException("AI 診断サービスが利用できません")
        return ResponseEntity.ok(service.previewPrompt(auth, targetFolder, uid))
    }
}
