package com.example.mailapp.dto

data class LoginRequest constructor(
    var username: String? = null,
    var password: String? = null,
    var serverId: String? = null
)
