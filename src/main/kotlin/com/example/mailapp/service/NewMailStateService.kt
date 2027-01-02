package com.example.mailapp.service

import com.example.mailapp.dto.FolderDto
import com.example.mailapp.dto.FolderRole
import com.example.mailapp.service.cache.InMemoryNewMailStateStore
import com.example.mailapp.service.cache.NewMailStateStore
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import java.time.Duration

/**
 * 受信箱に、前回の確認より後に届いた未読の件数を判定するサービス。
 * メールが届くのは受信箱だけで、ほかのフォルダーで増えるのは移動したメールのため、受信箱だけを対象とする。
 */
@Service
class NewMailStateService @Autowired constructor(
    private val store: NewMailStateStore
) {
    constructor() : this(InMemoryNewMailStateStore())

    fun storageType(): String = store.storageType()

    fun buildAccountKey(serverId: String?, username: String): String =
        "${serverId?.takeIf { it.isNotBlank() } ?: "default"}:$username"

    data class Evaluation(
        val folders: List<FolderDto>,
        val commit: () -> Unit
    )

    /**
     * 受信箱の recentCount に新着件数を入れて返す。確認済みの位置は commit() で進める。
     * 結果が画面に届く前に位置だけが進むと見逃しになるため、commit() はレスポンスの送信後に呼ぶ。
     * 判定に失敗したときは位置を進めず、次の確認で数え直す。
     *
     * @param countUnseen UID の範囲（両端を含む）にある未読の件数を返す処理。新着の候補があるときだけ呼ぶ
     */
    fun evaluate(
        accountKey: String,
        folders: List<FolderDto>,
        countUnseen: (fromUid: Long, toUid: Long) -> Int
    ): Evaluation {
        val inbox = folders.firstOrNull { it.role == FolderRole.INBOX }
        val uidNext = inbox?.uidNext ?: return Evaluation(folders) {}

        val newCount = try {
            val previous = store.loadInboxUidNext(accountKey)
            if (previous == null || uidNext <= previous || inbox.unreadCount == 0) {
                0
            } else {
                countUnseen(previous, uidNext - 1)
            }
        } catch (e: Exception) {
            log.warn("Failed to evaluate new mail; retrying on next check: {}", e.message)
            return Evaluation(folders) {}
        }

        return Evaluation(folders.map { if (it === inbox) it.copy(recentCount = newCount) else it }) {
            store.saveInboxUidNext(accountKey, uidNext, UID_NEXT_TTL)
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(NewMailStateService::class.java)

        /** 久しぶりに開いたときにも、その間に届いた件数を出せる長さにする */
        internal val UID_NEXT_TTL: Duration = Duration.ofDays(365)
    }
}
