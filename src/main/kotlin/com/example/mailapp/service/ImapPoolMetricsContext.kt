package com.example.mailapp.service

import jakarta.servlet.http.HttpServletResponse

/**
 * リクエスト単位の IMAP コネクションプール HIT / MISS 状態を保持し、
 * レスポンスヘッダー（`X-Imap-Pool`）へ即時反映するための ThreadLocal コンテキスト。
 */
object ImapPoolMetricsContext {
    const val HEADER_NAME = "X-Imap-Pool"

    private data class State(
        var hits: Int = 0,
        var misses: Int = 0,
        val response: HttpServletResponse? = null,
        var skipPoolReturnOnMiss: Boolean = false
    )

    private val current = ThreadLocal<State?>()

    fun start(response: HttpServletResponse? = null) {
        current.set(State(response = response))
    }

    fun recordHit() {
        val state = current.get() ?: return
        state.hits++
        writeHeaderIfPossible(state)
    }

    fun recordMiss() {
        val state = current.get() ?: return
        state.misses++
        writeHeaderIfPossible(state)
    }

    fun currentStatus(): String? {
        val state = current.get() ?: return null
        return when {
            state.hits > 0 && state.misses == 0 -> "HIT"
            state.hits == 0 && state.misses > 0 -> "MISS"
            state.hits > 0 && state.misses > 0 -> "HIT/MISS"
            else -> null
        }
    }

    fun shouldSkipPoolReturnOnMiss(): Boolean = current.get()?.skipPoolReturnOnMiss == true

    fun <T> withSkipPoolReturnOnMiss(skip: Boolean, block: () -> T): T {
        val existing = current.get()
        if (existing != null) {
            val prev = existing.skipPoolReturnOnMiss
            existing.skipPoolReturnOnMiss = skip
            return try {
                block()
            } finally {
                existing.skipPoolReturnOnMiss = prev
            }
        }
        current.set(State(skipPoolReturnOnMiss = skip))
        return try {
            block()
        } finally {
            current.remove()
        }
    }

    fun clear() {
        current.remove()
    }

    private fun writeHeaderIfPossible(state: State) {
        val response = state.response ?: return
        if (response.isCommitted) return
        val status = when {
            state.hits > 0 && state.misses == 0 -> "HIT"
            state.hits == 0 && state.misses > 0 -> "MISS"
            state.hits > 0 && state.misses > 0 -> "HIT/MISS"
            else -> return
        }
        response.setHeader(HEADER_NAME, status)
    }
}
