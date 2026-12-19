package com.example.mailapp.service.cache

import com.example.mailapp.dto.AiMailAnalysisResponse
import java.time.Duration

/**
 * メール単位（userKey + folder + uid）の AI 診断結果キャッシュサービス。
 * プロンプトやモデルの変更でも過去分のキャッシュを保持し、必要時のみ再診断で上書きします。
 */
interface AiAnalysisCacheService {

    fun get(
        userKey: String,
        folder: String,
        uid: Long
    ): AiMailAnalysisResponse?

    /**
     * 複数 UID の AI 診断キャッシュを一括取得します。未診断の UID はマップに含まれません。
     */
    fun getBatch(
        userKey: String,
        folder: String,
        uids: Collection<Long>
    ): Map<Long, AiMailAnalysisResponse>

    fun put(
        userKey: String,
        folder: String,
        uid: Long,
        result: AiMailAnalysisResponse,
        ttl: Duration? = null
    )

    /**
     * 指定フォルダー・UID 群のキャッシュを削除します（削除・移動後のゾンビ防止）。
     */
    fun evictBatch(userKey: String, folder: String, uids: Collection<Long>)

    /**
     * 指定フォルダー配下のキャッシュをすべて削除します（フォルダー削除・名前変更時）。
     */
    fun evictFolder(userKey: String, folder: String)

    /**
     * IMAP MOVE + COPYUID で新 UID が判明した場合、キャッシュを移動先へ引き継ぎつつ移動元を削除します。
     */
    fun transferBatch(
        userKey: String,
        sourceFolder: String,
        targetFolder: String,
        sourceUids: List<Long>,
        destUids: List<Long>
    )

    fun clear()
}
