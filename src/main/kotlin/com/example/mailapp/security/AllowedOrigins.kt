package com.example.mailapp.security

/**
 * 許可オリジン (cors.allowed-origin-patterns) の照合。CORS と Origin 検証の両方で使用する。
 * `*` は書かれた部分（スキーム・ホスト・ポート）の中だけに一致する。
 * IP アドレスの `*` は数字だけに一致させる（`192.168.*` が `192.168.evil.example` に一致するのを防ぐ）。
 */
class AllowedOrigins(patterns: String) {

    private val regexes: List<Regex> = patterns
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { Regex(toRegex(it), RegexOption.IGNORE_CASE) }

    fun matches(origin: String): Boolean = regexes.any { it.matches(origin) }

    companion object {
        private val ORIGIN_PATTERN = Regex("""([^:/]+)://(.+?)(?::([0-9*]+))?""")
        private val IP_HOST_PATTERN = Regex("""[0-9.*]*[0-9][0-9.*]*""")

        private fun toRegex(pattern: String): String {
            val match = ORIGIN_PATTERN.matchEntire(pattern) ?: return expand(pattern, ".*")
            val (scheme, host, port) = match.destructured
            val hostWildcard = if (IP_HOST_PATTERN.matches(host)) "[0-9.]*" else "[^/:]*"
            val portRegex = if (port.isEmpty()) "" else ":" + expand(port, "[0-9]*")
            return expand(scheme, "[^/:]*") + "://" + expand(host, hostWildcard) + portRegex
        }

        private fun expand(glob: String, wildcard: String): String =
            glob.split("*").joinToString(wildcard) { Regex.escape(it) }
    }
}
