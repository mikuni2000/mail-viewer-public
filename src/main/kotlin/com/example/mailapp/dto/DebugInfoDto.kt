package com.example.mailapp.dto

@JvmRecord
data class DebugSectionDto(
    val id: String,
    val title: String,
    val entries: Map<String, Any>
)

@JvmRecord
data class DebugInfoResponseDto(
    val sections: List<DebugSectionDto>,
    val env: Map<String, String>
)
