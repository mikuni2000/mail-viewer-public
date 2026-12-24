package com.example.mailapp.controller

import com.example.mailapp.dto.DomainInfoDto
import com.example.mailapp.security.CurrentMailAccount
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import com.example.mailapp.service.RdapService
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * ドメイン登録情報（RDAP）問い合わせ用 REST コントローラー。
 */
@RestController
@RequestMapping("/api")
@Tag(name = "DomainInfo", description = "RDAP ドメイン登録情報照会")
class DomainInfoController(
    private val rdapService: RdapService
) {

    /**
     * ドメイン登録情報（RDAP）問い合わせAPI（要ログイン）
     */
    @GetMapping("/domain-info")
    fun getDomainInfo(
        @RequestParam domain: String,
        @CurrentMailAccount auth: AuthenticatedAccount
    ): ResponseEntity<DomainInfoDto> =
        ResponseEntity.ok(rdapService.lookupDomain(domain))
}
