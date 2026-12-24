package com.example.mailapp.dto

@JvmRecord
data class CreateFolderRequest(
    val name: String? = null
)

@JvmRecord
data class CreateFolderResponseDto(
    val success: Boolean,
    val name: String
)

@JvmRecord
data class RenameFolderRequest(
    val oldName: String? = null,
    val newName: String? = null
)

@JvmRecord
data class RenameFolderResponseDto(
    val success: Boolean,
    val oldName: String,
    val newName: String,
    val updatedSortRulesCount: Int
)

@JvmRecord
data class DeleteFolderResponseDto(
    val success: Boolean,
    val folder: String
)

@JvmRecord
data class AppendEmlResponseDto(
    val success: Boolean,
    val folder: String
)
