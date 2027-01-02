package com.example.mailapp.client

/**
 * 同時接続数の上限に達し、待機時間内に接続枠を確保できなかった場合の例外（HTTP 503 相当）。
 */
class MailBusyException(message: String?) : MailClientException(message)
