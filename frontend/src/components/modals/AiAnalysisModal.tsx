'use client';

import React, { useState } from 'react';
import { AiMailAnalysis, AiPromptPreview } from '../../types/mail';
import { Modal, ModalCloseButton } from '../common/Modal';
import { getPhishingScoreColors, getQualityScoreColors } from '../mail/AiScoreBadges';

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
      dialogStyle={{
        maxHeight: '90dvh',
        display: 'flex',
        flexDirection: 'column',
        overflow: 'hidden',
      }}
    >
      <div className="modal-header" style={{ flexShrink: 0 }}>
        <h2 id="ai-analysis-modal-title" className="modal-title">
          AI メール診断結果
        </h2>
        <ModalCloseButton onClick={onClose} />
      </div>

      <div
        className="modal-body"
        style={{
          display: 'flex',
          flexDirection: 'column',
          gap: '14px',
          flex: '1 1 auto',
          minHeight: 0,
          overflowY: 'auto',
          WebkitOverflowScrolling: 'touch',
          paddingRight: '2px',
        }}
      >
        {loading && (
          <div style={{ padding: '28px 12px', textAlign: 'center', color: 'var(--text-secondary)' }}>
            <div style={{ fontSize: '1rem', fontWeight: 600, marginBottom: '6px' }}>
              AI がメールを診断しています...
            </div>
            <div style={{ fontSize: '0.85rem' }}>
              認証情報・リンク構造・本文の文脈を解析中です
            </div>
          </div>
        )}

        {!loading && error && (
          <div
            style={{
              padding: '12px 14px',
              borderRadius: '8px',
              border: '1px solid rgba(220, 38, 38, 0.35)',
              backgroundColor: 'rgba(220, 38, 38, 0.08)',
              color: '#dc2626',
              fontSize: '0.92rem',
            }}
          >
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
            <div
              style={{
                display: 'grid',
                gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))',
                gap: '12px',
              }}
            >
              {/* 指標A: フィッシング安全度 */}
              <div
                style={{
                  border: '1px solid var(--border-color)',
                  borderRadius: '10px',
                  padding: '12px 14px',
                  background: 'var(--bg-subtle)',
                }}
              >
                <div style={{ fontSize: '0.8rem', color: 'var(--text-secondary)', marginBottom: '4px' }}>
                  指標A：フィッシング安全度（高いほど安全）
                </div>
                <div style={{ display: 'flex', alignItems: 'baseline', gap: '8px', marginBottom: '8px' }}>
                  <span
                    style={{
                      fontSize: '1.6rem',
                      fontWeight: 700,
                      color: phishingColor,
                    }}
                  >
                    {safetyScore}
                  </span>
                  <span style={{ fontSize: '0.85rem', color: 'var(--text-muted)' }}>/ 100</span>
                  <span
                    style={{
                      marginLeft: 'auto',
                      fontSize: '0.82rem',
                      fontWeight: 700,
                      padding: '2px 8px',
                      borderRadius: '999px',
                      color: '#fff',
                      backgroundColor: phishingColor,
                    }}
                  >
                    {result.phishingRank}
                  </span>
                </div>
                <div
                  style={{
                    height: '6px',
                    borderRadius: '999px',
                    backgroundColor: 'var(--border-color)',
                    overflow: 'hidden',
                  }}
                >
                  <div
                    style={{
                      width: `${safetyScore}%`,
                      height: '100%',
                      backgroundColor: phishingColor,
                    }}
                  />
                </div>
              </div>

              {/* 指標B: 配信品質スコア */}
              <div
                style={{
                  border: '1px solid var(--border-color)',
                  borderRadius: '10px',
                  padding: '12px 14px',
                  background: 'var(--bg-subtle)',
                }}
              >
                <div style={{ fontSize: '0.8rem', color: 'var(--text-secondary)', marginBottom: '4px' }}>
                  指標B：配信品質・レピュテーション適合度
                </div>
                <div style={{ display: 'flex', alignItems: 'baseline', gap: '8px', marginBottom: '8px' }}>
                  <span
                    style={{
                      fontSize: '1.6rem',
                      fontWeight: 700,
                      color: qualityColor,
                    }}
                  >
                    {result.qualityScore}
                  </span>
                  <span style={{ fontSize: '0.85rem', color: 'var(--text-muted)' }}>/ 100</span>
                  <span
                    style={{
                      marginLeft: 'auto',
                      fontSize: '0.82rem',
                      fontWeight: 700,
                      padding: '2px 8px',
                      borderRadius: '999px',
                      color: '#fff',
                      backgroundColor: qualityColor,
                    }}
                  >
                    {result.qualityRank}
                  </span>
                </div>
                <div
                  style={{
                    height: '6px',
                    borderRadius: '999px',
                    backgroundColor: 'var(--border-color)',
                    overflow: 'hidden',
                  }}
                >
                  <div
                    style={{
                      width: `${Math.min(100, Math.max(0, result.qualityScore))}%`,
                      height: '100%',
                      backgroundColor: qualityColor,
                    }}
                  />
                </div>
              </div>
            </div>

            {/* 判定基準（メール種別） */}
            {(() => {
              const modeInfo = formatAppliedModeLabel(result.appliedMode);
              return (
                <div style={{ fontSize: '0.84rem', color: 'var(--text-secondary)' }}>
                  メール種別（判定基準）:{' '}
                  <span
                    style={{
                      display: 'inline-block',
                      padding: '2px 8px',
                      borderRadius: '6px',
                      border: '1px solid var(--border-color)',
                      background: 'var(--bg-card)',
                      color: 'var(--text-primary)',
                      fontWeight: 600,
                    }}
                    title={modeInfo.title}
                  >
                    {modeInfo.label}
                  </span>
                </div>
              );
            })()}

            {/* 受け取り方アドバイス */}
            <div
              style={{
                border: '1px solid var(--border-color)',
                borderLeft: `4px solid ${phishingColor}`,
                borderRadius: '8px',
                padding: '10px 12px',
                background: 'var(--bg-card)',
              }}
            >
              <div style={{ fontSize: '0.85rem', fontWeight: 700, marginBottom: '4px', color: 'var(--text-primary)' }}>
                受け取り方アドバイス
              </div>
              <div style={{ fontSize: '0.9rem', lineHeight: 1.55, color: 'var(--text-primary)', whiteSpace: 'pre-wrap' }}>
                {result.advice}
              </div>
            </div>

            {/* セキュリティ診断根拠 */}
            <div>
              <div style={{ fontSize: '0.88rem', fontWeight: 700, marginBottom: '6px', color: 'var(--text-primary)' }}>
                セキュリティ診断根拠
              </div>
              {result.securityReasons.length > 0 ? (
                <ul style={{ margin: 0, paddingLeft: '20px', fontSize: '0.88rem', lineHeight: 1.55, color: 'var(--text-secondary)' }}>
                  {result.securityReasons.map((reason, idx) => (
                    <li key={idx}>{reason}</li>
                  ))}
                </ul>
              ) : (
                <div style={{ fontSize: '0.85rem', color: 'var(--text-muted)' }}>特記事項なし</div>
              )}
            </div>

            {/* 配信品質・レピュテーション診断根拠 */}
            <div>
              <div style={{ fontSize: '0.88rem', fontWeight: 700, marginBottom: '6px', color: 'var(--text-primary)' }}>
                配信品質・レピュテーション診断根拠
              </div>
              {result.qualityReasons.length > 0 ? (
                <ul style={{ margin: 0, paddingLeft: '20px', fontSize: '0.88rem', lineHeight: 1.55, color: 'var(--text-secondary)' }}>
                  {result.qualityReasons.map((reason, idx) => (
                    <li key={idx}>{reason}</li>
                  ))}
                </ul>
              ) : (
                <div style={{ fontSize: '0.85rem', color: 'var(--text-muted)' }}>特記事項なし</div>
              )}
            </div>

            {/* メタ情報 */}
            <div
              style={{
                display: 'flex',
                flexWrap: 'wrap',
                gap: '8px',
                alignItems: 'center',
                justifyContent: 'space-between',
                fontSize: '0.78rem',
                color: 'var(--text-muted)',
                borderTop: '1px solid var(--border-color)',
                paddingTop: '8px',
              }}
            >
              <span>
                プロバイダ: {result.provider} / {result.model}
                {result.promptVersion ? ` (${result.promptVersion})` : ''}
              </span>
              <span style={{ display: 'inline-flex', alignItems: 'center', gap: '8px' }}>
                <span>{result.cached ? 'キャッシュから表示' : '新規 AI 診断'}</span>
                {onTogglePromptPreview && (
                  <button
                    type="button"
                    className="btn-auth-toggle-compact"
                    onClick={onTogglePromptPreview}
                    title="このメールの AI 診断で使用するプロンプト（System / User）を確認します"
                  >
                    {promptOpen ? 'プロンプトを隠す ▲' : 'プロンプトを確認 ▼'}
                  </button>
                )}
              </span>
            </div>

            {promptOpen && (
              <div
                style={{
                  display: 'flex',
                  flexDirection: 'column',
                  gap: '10px',
                  padding: '10px 12px',
                  borderRadius: '8px',
                  border: '1px solid var(--border-color)',
                  background: 'var(--bg-subtle)',
                }}
              >
                {promptLoading && (
                  <div style={{ fontSize: '0.84rem', color: 'var(--text-secondary)' }}>
                    プロンプトを読み込み中...
                  </div>
                )}
                {!promptLoading && promptError && (
                  <div style={{ fontSize: '0.84rem', color: '#dc2626' }}>{promptError}</div>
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
                        <div
                          style={{
                            display: 'flex',
                            justifyContent: 'space-between',
                            alignItems: 'center',
                            marginBottom: '4px',
                          }}
                        >
                          <strong style={{ fontSize: '0.8rem', color: 'var(--text-primary)' }}>
                            {item.title}
                          </strong>
                          <button
                            type="button"
                            className="btn-auth-toggle-compact"
                            onClick={() => void handleCopyPrompt(item.key, item.text)}
                          >
                            {copiedTarget === item.key ? 'コピー済み' : 'コピー'}
                          </button>
                        </div>
                        <pre
                          style={{
                            margin: 0,
                            padding: '8px 10px',
                            borderRadius: '6px',
                            border: '1px solid var(--border-color)',
                            background: 'var(--bg-card)',
                            color: 'var(--text-secondary)',
                            fontSize: '0.74rem',
                            lineHeight: 1.45,
                            whiteSpace: 'pre-wrap',
                            wordBreak: 'break-word',
                            maxHeight: '180px',
                            overflowY: 'auto',
                          }}
                        >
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

      <div
        className="modal-footer"
        style={{
          display: 'flex',
          gap: '8px',
          justifyContent: 'flex-end',
          flexShrink: 0,
          paddingTop: '12px',
          marginTop: '8px',
          borderTop: '1px solid var(--border-color)',
        }}
      >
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
