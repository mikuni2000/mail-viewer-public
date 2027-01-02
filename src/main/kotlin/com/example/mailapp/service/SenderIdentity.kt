package com.example.mailapp.service

import com.example.mailapp.dto.FromHeaderDto

/**
 * 振り分けの判定に使う差出人。小文字にそろえる。
 */
data class SenderIdentity(val address: String) {

    /** 当てはまる設定の値。細かい設定を優先するため、アドレス、ドメイン、その上のドメインの順に並べる */
    val candidates: Sequence<String>
        get() = sequenceOf(address) +
            generateSequence(address.substringAfterLast('@')) { it.substringAfter('.', "").ifEmpty { null } }

    companion object {
        fun from(header: FromHeaderDto?): SenderIdentity? = ofAddress(header?.address)

        /** アドレスの形になっていなければ null */
        fun ofAddress(raw: String?): SenderIdentity? {
            val address = raw?.trim()?.lowercase() ?: return null
            val at = address.lastIndexOf('@')
            if (at <= 0 || !isDomain(address.substring(at + 1))) return null
            return SenderIdentity(address)
        }

        fun isDomain(value: String): Boolean =
            value.isNotEmpty() && value.none { it.isWhitespace() || it == '@' }
    }
}
