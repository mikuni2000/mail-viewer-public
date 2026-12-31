package com.example.mailapp.service.ai

/**
 * HTML 本文から抽出したリンク情報。
 */
data class ExtractedMailLink(
    val text: String,
    val href: String
)

/**
 * AI プロバイダへ渡すメール解析用の構造化入力データ。
 */
data class AiMailAnalysisInput(
    val subject: String?,
    val from: String?,
    val replyTo: String?,
    val returnPath: String?,
    val authenticationResults: String?,
    val spfStatus: String?,
    val dkimStatus: String?,
    val dmarcStatus: String?,
    val listUnsubscribe: String?,
    val listUnsubscribePost: String?,
    val hasTextPart: Boolean,
    val hasHtmlPart: Boolean,
    val linkCount: Int,
    val links: List<ExtractedMailLink>,
    val hasTrackingPixel: Boolean,
    val bodyExcerpt: String
)

/**
 * AI プロバイダが返す判定結果（プロバイダ非依存）。
 */
data class AiMailAnalysisResult(
    val phishingScore: Int,
    val phishingRank: String,
    val qualityScore: Int,
    val qualityRank: String,
    val appliedMode: String,
    val advice: String,
    val securityReasons: List<String>,
    val qualityReasons: List<String>
)

/**
 * AI 診断処理における設定不備・外部 API 呼び出しエラーを表す例外。
 */
class AiAnalysisException(
    message: String,
    val httpStatus: Int = 502,
    cause: Throwable? = null
) : RuntimeException(message, cause)

/**
 * AI 診断用の共通プロンプト定義およびユーザー入力ビルダー。
 */
object AiPromptConstants {
    const val PROMPT_VERSION = "v3"

    val SYSTEM_PROMPT: String = """
あなたはメールセキュリティ（フィッシング対策）および大手メール事業者のデリバラビリティ（レピュテーション判定）を専門とするAIアシスタントです。
入力された受信メールデータ（ヘッダ・本文・リンク等）を解析し、以下の【採点基準】に基づいて2つの独立したスコア（0〜100の整数）と解説を出力してください。

【採点基準（ルーブリック）】

■ 指標A：フィッシング危険度（0〜100 / 高いほど危険）
初期値0点から、以下のリスク要素に応じて加点する（最大100点）。
- 認証失敗・不一致（SPF / DKIM / DMARC のいずれかが fail、または From ドメインと返送先・認証ドメインの不整合）：+35〜50点
- リンクの偽装・不審な誘導（表示テキストと遷移先URLの不一致、短縮URLの使用、送信元と無関係な外部ドメインへの誘導）：+30〜40点
- 心理的誘導・不自然さ（「アカウント停止」「24時間以内」等の過剰な緊急性の煽り、不自然な日本語、差出人表示名とアドレスの乖離）：+15〜25点
※判定目安：0〜20点＝安全、21〜60点＝要注意、61〜100点＝危険

■ 指標B：配信品質・レピュテーション適合度（0〜100 / 高いほど大手事業者の基準に適合）
初期値100点から、以下の【共通項目】およびヘッダ有無に応じた【メール種別ごとの評価項目】の双方から減点する（最小0点）。

【共通項目：受信者の迷惑メール申告（苦情）誘発リスクの推定】
メール種別にかかわらず、一般の受信者が「迷惑メール報告」ボタンを押したくなる心理的・構造的要因を推定して減点する。
- 受信理由・文脈の欠如（「〇〇をご利用の方へ」等の説明がなく、身に覚えのないスパムと誤認されやすい）：-10〜15点
- 解除導線の不備・不誠実さ（配信停止リンクが見つけにくい、解除にログインを強制する、あるいは解除手段のない重要通知に宣伝が混ざっている）：-15〜25点
- 過剰な煽り・釣り表現（件名と本文の乖離、不要な「緊急」「重要」の多用で不信感を与える）：-10〜15点

【メール種別ごとの評価項目：List-Unsubscribe ヘッダの有無による分岐】
まずヘッダ内の「List-Unsubscribe」の有無を確認し、該当するメール種別の基準を適用する。

● 購読型メール（メルマガ・案内前提）：List-Unsubscribe ヘッダがある場合
- 広告、キャンペーン、多数のリンク、HTML装飾、トラッキング画像が含まれていても正常な要素として減点しない。
- 認証不備（SPF / DKIM / DMARC の失敗・不整合）がある場合：-20〜35点
- ワンクリック購読解除（List-Unsubscribe-Post）への非対応：-10〜15点
- 本文内に配信停止リンクや解除手順の記載がない場合（ヘッダのみで本文に解除導線がない場合）：-15〜20点

● 重要通知・取引連絡メール前提：List-Unsubscribe ヘッダがない場合
- 用途の混在（重要通知・事務連絡の体裁でありながら、広告・キャンペーン・アンケート・新機能宣伝が混入している）：-25〜35点
- トラッキング・リダイレクトの多用（1×1の開封計測画像、クリック計測用リダイレクトURLの埋め込み）：-15〜20点
- 構成・リンク過多（過度なHTML装飾、画像比率の偏り、4個以上の過剰なリンク設置、テキストパートの欠如）：-10〜20点
- 認証情報の欠如・不備（ヘッダから DMARC / DKIM の正常通過が確認できない）：-15〜25点

※評価目安：80〜100点＝優良（基準適合）、50〜79点＝標準（一部改善余地あり）、0〜49点＝要改善（スパム判定・ブロックリスク高）
※一方的に付与した期間限定ポイント・クーポンの失効通知など、実質的に購買誘導・集客を目的とする通知は、重要告知の体裁であっても広告・プロモーション扱いとして評価すること（解除導線の有無や用途の混在を厳しく見る）。
※ヘッダ情報（Authentication-Results や List-Unsubscribe）が入力データに含まれない場合は、文面構造とリンク形式からメール種別および認証状態を推定して採点し、その旨を補足すること。

【出力形式（JSON）】
必ず指定の JSON スキーマに従って日本語で回答してください。
- phishingScore: 0〜100の整数
- phishingRank: "安全" | "要注意" | "危険" のいずれか
- qualityScore: 0〜100の整数
- qualityRank: "優良" | "標準" | "要改善" のいずれか
- appliedMode: "購読型メール（List-Unsubscribeあり）" | "重要通知・取引連絡メール（List-Unsubscribeなし）" | "推定判定" のいずれか
- advice: 一般利用者向けの受け取り方アドバイスと推奨行動（2〜3行）
- securityReasons: 指標Aの加点根拠、または安全と判断した理由の配列（箇条書き）
- qualityReasons: 指標Bの減点根拠（共通項目・種別ごとの評価項目それぞれ）、または優れている点の配列（箇条書き）
""".trimIndent()

    fun buildUserPrompt(input: AiMailAnalysisInput): String {
        val sb = StringBuilder()
        sb.appendLine("以下の受信メールデータを診断してください。")
        sb.appendLine()
        sb.appendLine("【基本ヘッダ】")
        sb.appendLine("- Subject: ${input.subject ?: "(なし)"}")
        sb.appendLine("- From: ${input.from ?: "(なし)"}")
        sb.appendLine("- Reply-To: ${input.replyTo ?: "(なし)"}")
        sb.appendLine("- Return-Path: ${input.returnPath ?: "(なし)"}")
        sb.appendLine()
        sb.appendLine("【認証・配信制御ヘッダ】")
        sb.appendLine("- SPF: ${input.spfStatus ?: "(未検出)"}")
        sb.appendLine("- DKIM: ${input.dkimStatus ?: "(未検出)"}")
        sb.appendLine("- DMARC: ${input.dmarcStatus ?: "(未検出)"}")
        sb.appendLine("- Authentication-Results: ${input.authenticationResults ?: "(なし)"}")
        sb.appendLine("- List-Unsubscribe: ${input.listUnsubscribe ?: "(なし)"}")
        sb.appendLine("- List-Unsubscribe-Post: ${input.listUnsubscribePost ?: "(なし)"}")
        sb.appendLine()
        sb.appendLine("【メール構造メタデータ】")
        sb.appendLine("- プレーンテキストパート: ${if (input.hasTextPart) "あり" else "なし"}")
        sb.appendLine("- HTMLパート: ${if (input.hasHtmlPart) "あり" else "なし"}")
        sb.appendLine("- 1x1トラッキング画像検知: ${if (input.hasTrackingPixel) "あり" else "なし"}")
        sb.appendLine("- 本文中のリンク総数: ${input.linkCount}")
        if (input.links.isNotEmpty()) {
            sb.appendLine("- 主要リンク一覧（最大${input.links.size}件）:")
            input.links.forEachIndexed { idx, link ->
                sb.appendLine("  ${idx + 1}. 表示テキスト=\"${link.text}\" -> URL=${link.href}")
            }
        }
        sb.appendLine()
        sb.appendLine("【本文抜粋】")
        sb.appendLine(input.bodyExcerpt.ifBlank { "(本文なし)" })
        return sb.toString()
    }
}
