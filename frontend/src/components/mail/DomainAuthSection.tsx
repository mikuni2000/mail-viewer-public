'use client';

import React, { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import {
  MailDetail,
  DomainInfo,
  isBeforeDmarcSupport,
  formatDomainAge,
  formatDomainInfoTooltip,
  formatRegistrationDate,
  getChipClass,
  getDomainAuthBadgeText,
  parseListUnsubscribeInfo,
} from '../../types/mail';
import { AiSparklesIcon, PromoBubbleIcon } from '../common/MailIcons';
import { Modal, ModalCloseButton } from '../common/Modal';
import { AiScoreBadges } from './AiScoreBadges';

export interface DomainAuthSectionProps {
  detail: MailDetail;
  isSentOrDraft: boolean;
  shouldShowDomainAge: boolean;
  authDomainLoading: boolean;
  authDomainInfo: DomainInfo | null;
  isMobile?: boolean;
  aiAnalysisEnabled?: boolean;
  aiAnalysisLoading?: boolean;
  onAnalyzeWithAi?: () => void;
}

export function DomainAuthSection({
  detail,
  isSentOrDraft,
  shouldShowDomainAge,
  authDomainLoading,
  authDomainInfo,
  isMobile = false,
  aiAnalysisEnabled = false,
  aiAnalysisLoading = false,
  onAnalyzeWithAi,
}: DomainAuthSectionProps) {
  const [isUnsubscribeModalOpen, setIsUnsubscribeModalOpen] = useState(false);

  useEffect(() => {
    setIsUnsubscribeModalOpen(false);
  }, [detail.uid, detail.folder]);

  if (isSentOrDraft) {
    return null;
  }

  const dmarcStatus = detail.authResult?.dmarc?.status?.trim();
  const normalizedStatus = dmarcStatus ? dmarcStatus.toLowerCase() : '';
  const unsubscribeInfo = parseListUnsubscribeInfo(detail.rawAllHeaders);
  const canOneClickUnsubscribe =
    Boolean(detail.hasOneClickUnsubscribe) || unsubscribeInfo.isOneClickSupported;
  const mailtoAddress = unsubscribeInfo.mailtoUrl
    ? unsubscribeInfo.mailtoUrl.replace(/^mailto:/i, '')
    : null;

  // 2025/10/01 以前の未検証メール（未検出またはnone）の場合はドメイン認証バッジ自体は非表示
  const hideAuthBadge =
    isBeforeDmarcSupport(detail.sentDate) && (!dmarcStatus || normalizedStatus === 'none');

  if (hideAuthBadge && !aiAnalysisEnabled && !canOneClickUnsubscribe) {
    return null;
  }

  const rawDomain = detail.authResult?.dmarc?.domain || detail.fromHeader?.domain || null;
  const authDisplayText = getDomainAuthBadgeText(dmarcStatus, rawDomain, detail.sentDate);

  const baseTitle = detail.authResult?.dmarc?.status
    ? `DMARC: ${detail.authResult.dmarc.status.toUpperCase()}`
    : isBeforeDmarcSupport(detail.sentDate)
    ? 'DMARC: 未検証 (対応前)'
    : 'DMARC: 未検出';
  const domainTooltip = shouldShowDomainAge
    ? formatDomainInfoTooltip(authDomainInfo, authDomainLoading, true)
    : '';
  const badgeTitle = domainTooltip ? `${baseTitle}\n${domainTooltip}` : baseTitle;

  return (
    <div
      className="detail-auth-inline-row"
      style={isMobile ? { margin: '4px 0' } : undefined}
    >
      {!hideAuthBadge && (
        <>
          {!isMobile && (
            <span className="auth-inline-label">
              <strong>ドメイン認証:</strong>
            </span>
          )}
          <strong
            className={`auth-dmarc-domain-tag ${getChipClass(detail.authResult?.dmarc?.status, detail.sentDate)}`}
            title={badgeTitle}
          >
            <span>{authDisplayText}</span>
          </strong>

          {/* DMARC PASSの場合のドメイン作成日情報（新規ドメインのみ警告テキスト表示、通常ドメイン・取得中は非表示） */}
          {shouldShowDomainAge &&
            !authDomainLoading &&
            authDomainInfo?.registrationDate &&
            authDomainInfo.isNewlyRegistered && (
              <span
                className="auth-domain-warning-text"
                title={`登録日: ${formatRegistrationDate(authDomainInfo.registrationDate)} - 新規取得ドメインのためフィッシング詐欺に注意してください`}
              >
                新規ドメイン: {formatRegistrationDate(authDomainInfo.registrationDate)}（
                {formatDomainAge(authDomainInfo.domainAgeDays)}）
              </span>
            )}
        </>
      )}

      {detail.aiAnalysisSummary && (
        <AiScoreBadges summary={detail.aiAnalysisSummary} />
      )}
      {aiAnalysisEnabled && onAnalyzeWithAi && (
        <button
          type="button"
          className="btn-auth-toggle-compact"
          onClick={onAnalyzeWithAi}
          disabled={aiAnalysisLoading}
          style={{
            gap: '4px',
            ...(aiAnalysisLoading ? { cursor: 'wait', opacity: 0.7 } : {}),
          }}
          title="AI による安全度・配信品質診断を実行します"
        >
          <AiSparklesIcon size={12} />
          <span>{aiAnalysisLoading ? 'AI 診断中...' : 'AI 診断'}</span>
        </button>
      )}
      {canOneClickUnsubscribe && (
        <button
          type="button"
          className="btn-auth-toggle-compact"
          onClick={() => setIsUnsubscribeModalOpen(true)}
          style={{ gap: '4px' }}
          title={
            unsubscribeInfo.httpsUrl
              ? `ワンクリック配信停止 (RFC 8058): ${unsubscribeInfo.httpsUrl}`
              : 'ワンクリック配信停止 (RFC 8058)'
          }
        >
          <span style={{ color: '#ef4444', display: 'inline-flex', alignItems: 'center' }}>
            <PromoBubbleIcon size={13} />
          </span>
          <span>配信停止</span>
        </button>
      )}

      {isUnsubscribeModalOpen &&
        typeof document !== 'undefined' &&
        createPortal(
          <Modal
            isOpen={isUnsubscribeModalOpen}
            onClose={() => setIsUnsubscribeModalOpen(false)}
            zIndex={1050}
            maxWidth="520px"
            ariaLabelledBy="unsubscribe-info-modal-title"
          >
            <div className="modal-header">
              <h2 id="unsubscribe-info-modal-title" className="modal-title">
                配信停止（未実装）
              </h2>
              <ModalCloseButton onClick={() => setIsUnsubscribeModalOpen(false)} />
            </div>

            <div
              style={{
                display: 'flex',
                flexDirection: 'column',
                gap: '12px',
                fontSize: '0.88rem',
                color: 'var(--text-secondary)',
                lineHeight: 1.55,
                marginBottom: '18px',
              }}
            >
              <p style={{ margin: 0 }}>配信停止の自動実行機能は未実装です。</p>

              {detail.rawAllHeaders == null ? (
                <div style={{ color: 'var(--text-muted)', fontSize: '0.84rem' }}>
                  ヘッダー情報を読み込み中です...
                </div>
              ) : unsubscribeInfo.httpsUrl || mailtoAddress ? (
                <>
                  <div style={{ fontSize: '0.82rem', color: 'var(--text-muted)' }}>
                    方式:{' '}
                    <span style={{ color: 'var(--text-primary)', fontWeight: 500 }}>
                      {unsubscribeInfo.isOneClickSupported
                        ? 'ワンクリック配信停止 (RFC 8058)'
                        : 'List-Unsubscribe (RFC 2369)'}
                    </span>
                  </div>

                  {unsubscribeInfo.httpsUrl && (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                      <span style={{ fontSize: '0.8rem', fontWeight: 600, color: 'var(--text-primary)' }}>
                        連携先 URL
                      </span>
                      <div
                        style={{
                          padding: '8px 10px',
                          borderRadius: '6px',
                          backgroundColor: 'var(--bg-body)',
                          border: '1px solid var(--border-color)',
                          color: 'var(--text-primary)',
                          fontSize: '0.82rem',
                          wordBreak: 'break-all',
                          userSelect: 'text',
                        }}
                      >
                        {unsubscribeInfo.httpsUrl}
                      </div>
                    </div>
                  )}

                  {!unsubscribeInfo.httpsUrl && mailtoAddress && (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: '4px' }}>
                      <span style={{ fontSize: '0.8rem', fontWeight: 600, color: 'var(--text-primary)' }}>
                        連携先メールアドレス
                      </span>
                      <div
                        style={{
                          padding: '8px 10px',
                          borderRadius: '6px',
                          backgroundColor: 'var(--bg-body)',
                          border: '1px solid var(--border-color)',
                          color: 'var(--text-primary)',
                          fontSize: '0.82rem',
                          wordBreak: 'break-all',
                          userSelect: 'text',
                        }}
                      >
                        {mailtoAddress}
                      </div>
                    </div>
                  )}
                </>
              ) : (
                <div style={{ color: 'var(--text-muted)', fontSize: '0.84rem' }}>
                  ヘッダーから連携先の URL・メールアドレスを取得できませんでした。
                </div>
              )}
            </div>

            <div className="modal-footer">
              <button
                type="button"
                className="btn btn-secondary"
                onClick={() => setIsUnsubscribeModalOpen(false)}
                style={{ padding: '8px 16px', fontSize: '0.88rem' }}
              >
                閉じる
              </button>
            </div>
          </Modal>,
          document.body
        )}
    </div>
  );
}

