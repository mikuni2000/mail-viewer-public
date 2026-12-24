package com.example.mailapp.security

/**
 * 現在のセッションで認証済みのメールアカウント（[SessionAccountResolver.AuthenticatedAccount]）を
 * コントローラーメソッドの引数へ注入するためのアノテーション。
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
annotation class CurrentMailAccount
