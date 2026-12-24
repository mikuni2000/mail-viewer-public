package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonInclude

@JvmRecord
data class FolderUidsResponseDto(
    val uids: List<Long>
)

@JvmRecord
data class BatchFlaggedResponseDto(
    val success: Boolean,
    val count: Int,
    val uids: List<Long>,
    val flagged: Boolean,
    val folder: String
)

@JsonInclude(JsonInclude.Include.NON_NULL)
@JvmRecord
data class BatchSeenResponseDto(
    val success: Boolean,
    val folder: String,
    val seen: Boolean,
    val all: Boolean? = null,
    val count: Int? = null,
    val uids: List<Long>? = null
)

@JvmRecord
data class BatchDeleteResponseDto(
    val success: Boolean,
    val count: Int,
    val uids: List<Long>
)
