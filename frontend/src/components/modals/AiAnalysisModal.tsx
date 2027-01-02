import React, { useState } from 'react';
import { AiMailAnalysis, AiPromptPreview } from '../../types/mail';
import { Modal, ModalCloseButton } from '../common/Modal';
import { getPhishingScoreColors, getQualityScoreColors } from '../../utils/aiScoreColors';
import styles from './AiAnalysisModal.module.css';

export interface AiAnalysisModalProps {
  isOpen: boolean;
  onClose: () => void;
  onReanalyze?: () => void;
  loading: boolean;
  result: AiMailAnalysis | null;
  error: string;
  subject: string;
  promptOpen?: boolean;
  promptLoading?: boolean;
  promptPreview?: AiPromptPreview | null;
  promptError?: string;
  onTogglePromptPreview?: () => void;
}

function formatAppliedModeLabel(appliedMode: string): { label: string; title: string } {
  if (appliedMode.includes('モード1') || appliedMode.includes('あり')) {
    return {
      label: '購読型メール（メルマガ・案内）',
      title: `判定種別: ${appliedMode}`,
    };
  }
  if (appliedMode.includes('モード2') || appliedMode.includes('なし')) {
    return {
      label: '重要通知・取引連絡メール',
      title: `判定種別: ${appliedMode}`,
    };
  }
  return {
    label: '文脈からの自動推定',
    title: `判定種別: ${appliedMode}`,
  };
}

interface ScoreCardProps {
  label: string;
  score: number;
  rank: string;
  color: string;
}

function ScoreCard({ label, score, rank, color }: ScoreCardProps) {
  return (
    <div className={styles.scoreCard}>
      <div className={styles.scoreLabel}>{label}</div>
      <div className={styles.scoreRow}>
        <span className={styles.score} style={{ color }}>
          {score}
        </span>
        <span className={styles.scoreMax}>/ 100</span>
        <span className={styles.rank} style={{ backgroundColor: color }}>
          {rank}
        </span>
      </div>
      <div className={styles.scoreTrack}>
        <div
          className={styles.scoreBar}
          style={{ width: `${Math.min(100, Math.max(0, score))}%`, backgroundColor: color }}
        />
      </div>
    </div>
  );
}

export function AiAnalysisModal({
  isOpen,
  onClose,
  onReanalyze,
  loading,
  result,
  error,
  promptOpen = false,
  promptLoading = false,
  promptPreview = null,
  promptError = '',
  onTogglePromptPreview,
}: AiAnalysisModalProps) {
  const [copiedTarget, setCopiedTarget] = useState<'system' | 'user' | null>(null);

  const handleCopyPrompt = async (kind: 'system' | 'user', text: string) => {
    try {
      await navigator.clipboard?.writeText(text);
      setCopiedTarget(kind);
      setTimeout(() => setCopiedTarget(null), 1500);
    } catch (_) {
      // ignore clipboard error
    }
  };
  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      ariaLabelledBy="ai-analysis-modal-title"
      maxWidth="640px"
      dialogClassName={styles.dialog}
    >
      <div className={`modal-header ${styles.header}`}>
        <h2 id="ai-analysis-modal-title" className="modal-title">
          AI メール診断結果
        </h2>
        <ModalCloseButton onClick={onClose} />
      </div>

      <div className={`modal-body ${styles.body}`}>
        {loading && (
          <div className={styles.loading}>
            <div className={styles.loadingTitle}>
              AI がメールを診断しています...
            </div>
            <div className={styles.loadingDetail}>
              認証情報・リンク構造・本文の文脈を解析中です
            </div>
          </div>
        )}

        {!loading && error && (
          <div className={styles.error}>
            {error}
          </div>
        )}

        {!loading && !error && result && (() => {
          const safetyScore = Math.min(100, Math.max(0, 100 - result.phishingScore));
          const phishingColor = getPhishingScoreColors(result.phishingScore).solid;
          const qualityColor = getQualityScoreColors(result.qualityScore).solid;
          return (
          <>
            {/* スコアカード2列 */}
            <div className={styles.scoreGrid}>
              <ScoreCard
                label="指標A：フィッシング安全度（高いほど安全）"
                score={safetyScore}
                rank={result.phishingRank}
                color={phishingColor}
              />
              <ScoreCard
                label="指標B：配信品質・レピュテーション適合度"
                score={result.qualityScore}
                rank={result.qualityRank}
                color={qualityColor}
              />
            </div>

            {/* 判定基準（メール種別） */}
            {(() => {
              const modeInfo = formatAppliedModeLabel(result.appliedMode);
              return (
                <div className={styles.mode}>
                  メール種別（判定基準）:{' '}
                  <span
                    className={styles.modeBadge}
                    title={modeInfo.title}
                  >
                    {modeInfo.label}
                  </span>
                </div>
              );
            })()}

            {/* 受け取り方アドバイス */}
            <div className={styles.advice} style={{ borderLeftColor: phishingColor }}>
              <div className={styles.adviceTitle}>
                受け取り方アドバイス
              </div>
              <div className={styles.adviceText}>
                {result.advice}
              </div>
            </div>

            {/* セキュリティ診断根拠 */}
            <div>
              <div className={styles.reasonsTitle}>
                セキュリティ診断根拠
              </div>
              {result.securityReasons.length > 0 ? (
                <ul className={styles.reasons}>
                  {result.securityReasons.map((reason, idx) => (
                    <li key={idx}>{reason}</li>
                  ))}
                </ul>
              ) : (
                <div className={styles.noReasons}>特記事項なし</div>
              )}
            </div>

            {/* 配信品質・レピュテーション診断根拠 */}
            <div>
              <div className={styles.reasonsTitle}>
                配信品質・レピュテーション診断根拠
              </div>
              {result.qualityReasons.length > 0 ? (
                <ul className={styles.reasons}>
                  {result.qualityReasons.map((reason, idx) => (
                    <li key={idx}>{reason}</li>
                  ))}
                </ul>
              ) : (
                <div className={styles.noReasons}>特記事項なし</div>
              )}
            </div>

            {/* メタ情報 */}
            <div className={styles.meta}>
              <span>
                プロバイダ: {result.provider} / {result.model}
                {result.promptVersion ? ` (${result.promptVersion})` : ''}
              </span>
              <span className={styles.metaActions}>
                <span>{result.cached ? 'キャッシュから表示' : '新規 AI 診断'}</span>
                {onTogglePromptPreview && (
                  <button
                    type="button"
                    className={`btn-text-link ${styles.link}`}
                    aria-expanded={promptOpen}
                    onClick={onTogglePromptPreview}
                    title="このメールの AI 診断で使用するプロンプト（System / User）を確認します"
                  >
                    {promptOpen ? 'プロンプトを隠す' : 'プロンプトを確認'}
                  </button>
                )}
              </span>
            </div>

            {promptOpen && (
              <div className={styles.promptPanel}>
                {promptLoading && (
                  <div className={styles.promptStatus}>
                    プロンプトを読み込み中...
                  </div>
                )}
                {!promptLoading && promptError && (
                  <div className={styles.promptError}>{promptError}</div>
                )}
                {!promptLoading && !promptError && promptPreview && (
                  <>
                    {(
                      [
                        {
                          key: 'system' as const,
                          title: `System Prompt (${promptPreview.promptVersion})`,
                          text: promptPreview.systemPrompt,
                        },
                        {
                          key: 'user' as const,
                          title: 'User Prompt（このメールの送信データ）',
                          text: promptPreview.userPrompt,
                        },
                      ]
                    ).map((item) => (
                      <div key={item.key}>
                        <div className={styles.promptHeader}>
                          <strong className={styles.promptTitle}>
                            {item.title}
                          </strong>
                          <button
                            type="button"
                            className={`btn-text-link ${styles.link}`}
                            onClick={() => void handleCopyPrompt(item.key, item.text)}
                          >
                            {copiedTarget === item.key ? 'コピー済み' : 'コピー'}
                          </button>
                        </div>
                        <pre className={styles.promptText}>
                          {item.text}
                        </pre>
                      </div>
                    ))}
                  </>
                )}
              </div>
            )}
          </>
          );
        })()}
      </div>

      <div className={`modal-footer ${styles.footer}`}>
        {onReanalyze && (
          <button
            type="button"
            className="btn btn-secondary"
            onClick={onReanalyze}
            disabled={loading}
            title="キャッシュを無視して最新の基準で再診断します"
          >
            {loading ? '診断中...' : '再診断'}
          </button>
        )}
        <button type="button" className="btn btn-secondary" onClick={onClose}>
          閉じる
        </button>
      </div>
    </Modal>
  );
}
