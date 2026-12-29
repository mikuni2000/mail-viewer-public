package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

/**
 * 送信者（Fromヘッダー）の構造化情報DTO。
 * 送信者の表示名、メールアドレス、ドメイン部、完全な生文字列表現を構造化して保持します。
 * これにより、一覧や詳細画面のヘッダーパネルにおいて、パース処理なしに0msで瞬時に表示可能となります。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JvmRecord
data class FromHeaderDto(
    val name: String?,      // 表示名（例: "GitHub", "山田 太郎"）
    val address: String?,   // メールアドレス（例: "notifications@github.com", "yamada@example.com"）
    val domain: String?,    // 送信元ドメイン（例: "github.com", "example.com"）
    val raw: String?        // ヘッダ文字列表現（例: "山田 太郎 <yamada@example.com>"）
)
