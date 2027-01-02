package com.example.mailapp.dto

/**
 * 振り分けの実施ごとに選ぶ内容。
 */
data class DispatchOptions(
    /** フラグ付きのメールも振り分けるか */
    val includeFlagged: Boolean = false
)
