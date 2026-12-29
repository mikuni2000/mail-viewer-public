package com.example.mailapp.service

import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

/**
 * JavaMail / Jakarta Mail のデバッグログから、メール本文およびメールヘッダー
 * （FETCH / APPEND によるリテラルデータ）を選択的に除外し、その他の IMAP プロトコル通信ログ
 * （コマンド、レスポンス、ステータス等）はそのまま標準出力等へ出力する PrintStream フィルター。
 * <p>本文・ヘッダーそれぞれ、出力する（true）/ 省略する（false）を指定できる。既定は両方とも省略。</p>
 */
class SanitizedMailDebugPrintStream constructor(
    target: PrintStream?,
    private val logHeader: Boolean = false,
    private val logBody: Boolean = false
) : PrintStream(target ?: System.out) {

    private val target: PrintStream = target ?: System.out
    private var inBodyLiteral = false
    private var remainingBytes: Long = 0

    @Synchronized
    override fun println(line: String?) {
        if (line == null) {
            if (!inBodyLiteral) {
                target.println()
            }
            return
        }

        if (inBodyLiteral) {
            if (IMAP_COMPLETION_PATTERN.matcher(line).find()) {
                inBodyLiteral = false
                target.println(line)
                return
            }
            // リテラル中に別の BODY/RFC822 リテラル開始行が来た場合は残りバイト数を更新する
            val nestedFetch = BODY_FETCH_PATTERN.matcher(line)
            if (nestedFetch.find()) {
                val section = "${nestedFetch.group(1) ?: ""} ${nestedFetch.group(2) ?: ""}".uppercase()
                val isHeader = section.contains("HEADER") || section.contains("MIME")
                if (!(if (isHeader) logHeader else logBody)) {
                    remainingBytes = nestedFetch.group(3)?.toLongOrNull() ?: 0L
                    return
                }
            }
            remainingBytes -= (line.toByteArray(StandardCharsets.UTF_8).size + 2).toLong()
            if (remainingBytes <= 0 && line.trim() == ")") {
                inBodyLiteral = false
                target.println(line)
            }
            // 本文・ヘッダー行はログ出力しない
            return
        }

        val mFetch = BODY_FETCH_PATTERN.matcher(line)
        if (mFetch.find()) {
            val section = "${mFetch.group(1) ?: ""} ${mFetch.group(2) ?: ""}".uppercase()
            val isHeader = section.contains("HEADER") || section.contains("MIME")
            val logThis = if (isHeader) logHeader else logBody
            if (!logThis) {
                inBodyLiteral = true
                remainingBytes = mFetch.group(3)?.toLongOrNull() ?: 0L
                target.println("$line${if (isHeader) " [ヘッダー省略: " else " [本文省略: "}$remainingBytes bytes]")
                return
            }
        }

        val mAppend = APPEND_PATTERN.matcher(line)
        if (!logBody && mAppend.find()) {
            inBodyLiteral = true
            remainingBytes = mAppend.group(1)?.toLongOrNull() ?: 0L
            target.println("$line [本文送信省略: $remainingBytes bytes]")
            return
        }

        if (!logHeader) {
            val mEnvelope = ENVELOPE_FETCH_PATTERN.matcher(line)
            if (mEnvelope.find()) {
                val prefix = mEnvelope.group(1)
                val bytesStr = mEnvelope.group(2)
                if (bytesStr != null) {
                    inBodyLiteral = true
                    remainingBytes = bytesStr.toLongOrNull() ?: 0L
                    target.println("$prefix [ヘッダー省略: $remainingBytes bytes]")
                } else {
                    target.println("$prefix [ヘッダー省略])")
                }
                return
            }
        }

        target.println(redactSensitiveAuth(line))
    }

    private fun redactSensitiveAuth(line: String): String =
        XOAUTH2_TOKEN_PATTERN.matcher(line).replaceAll("$1[XOAUTH2 TOKEN REDACTED]")

    @Synchronized
    override fun println() {
        if (!inBodyLiteral) {
            target.println()
        }
    }

    @Synchronized
    override fun print(s: String?) {
        if (!inBodyLiteral) {
            target.print(s)
        }
    }

    @Synchronized
    override fun print(obj: Any?) {
        if (!inBodyLiteral) {
            target.print(obj)
        }
    }

    @Synchronized
    override fun println(x: Any?) {
        println(x.toString())
    }

    @Synchronized
    override fun write(b: Int) {
        if (!inBodyLiteral) {
            target.write(b)
        }
    }

    @Synchronized
    override fun write(buf: ByteArray, off: Int, len: Int) {
        if (!inBodyLiteral) {
            target.write(buf, off, len)
        }
    }

    companion object {
        private val BODY_FETCH_PATTERN = Pattern.compile(
            "\\b(?:BODY(?:\\.PEEK)?\\[([^\\]]*)\\](?:<\\d+>)?|RFC822(?:\\.([A-Za-z]+))?)\\s*\\{(\\d+)\\}",
            Pattern.CASE_INSENSITIVE
        )

        private val APPEND_PATTERN = Pattern.compile(
            "APPEND\\b.*?\\{(\\d+)\\}",
            Pattern.CASE_INSENSITIVE
        )

        private val ENVELOPE_FETCH_PATTERN = Pattern.compile(
            "^(.*?FETCH\\b.*?\\bENVELOPE)\\s*\\(.*?(?:\\{(\\d+)\\})?\\s*$",
            Pattern.CASE_INSENSITIVE
        )

        private val IMAP_COMPLETION_PATTERN = Pattern.compile(
            "^[A-Za-z0-9_]+ (?:OK|NO|BAD)\\b",
            Pattern.CASE_INSENSITIVE
        )

        private val XOAUTH2_TOKEN_PATTERN = Pattern.compile(
            "(\\bAUTH(?:ENTICATE)?\\s+XOAUTH2\\s+)[A-Za-z0-9+/=_-]+",
            Pattern.CASE_INSENSITIVE
        )
    }
}
