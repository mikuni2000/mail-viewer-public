import React, { useEffect, useState } from 'react';
import {
  MailDetail,
  DomainInfo,
  getReceivedDate,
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
import styles from './DomainAuthSection.module.css';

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

  const receivedDate = getReceivedDate(detail);
  // 境界日より前に受信した未検証メール（未検出またはnone）の場合はドメイン認証バッジ自体は非表示
  const hideAuthBadge =
    isBeforeDmarcSupport(receivedDate) && (!dmarcStatus || normalizedStatus === 'none');

  if (hideAuthBadge && !aiAnalysisEnabled && !canOneClickUnsubscribe) {
    return null;
  }

  const rawDomain = detail.authResult?.dmarc?.domain || detail.fromHeader?.domain || null;
  const authDisplayText = getDomainAuthBadgeText(dmarcStatus, rawDomain, receivedDate);

  const baseTitle = detail.authResult?.dmarc?.status
    ? `DMARC: ${detail.authResult.dmarc.status.toUpperCase()}`
    : isBeforeDmarcSupport(receivedDate)
    ? 'DMARC: 未検証 (対応前)'
    : 'DMARC: 未検出';
  const domainTooltip = shouldShowDomainAge
    ? formatDomainInfoTooltip(authDomainInfo, authDomainLoading, true)
    : '';
  const badgeTitle = domainTooltip ? `${baseTitle}\n${domainTooltip}` : baseTitle;

  return (
    <div className="detail-auth-inline-row">
      {!hideAuthBadge && (
        <>
          {!isMobile && (
            <span className="auth-inline-label">
              <strong>ドメイン認証:</strong>
            </span>
          )}
          <strong
            className={`auth-dmarc-domain-tag ${getChipClass(detail.authResult?.dmarc?.status, receivedDate)}`}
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
          className={`btn-auth-toggle-compact ${styles.actionButton}`}
          onClick={onAnalyzeWithAi}
          disabled={aiAnalysisLoading}
          title="AI による安全度・配信品質診断を実行します"
        >
          <AiSparklesIcon size={12} />
          <span>{aiAnalysisLoading ? 'AI 診断中...' : 'AI 診断'}</span>
        </button>
      )}
      {canOneClickUnsubscribe && (
        <button
          type="button"
          className={`btn-auth-toggle-compact ${styles.actionButton}`}
          onClick={() => setIsUnsubscribeModalOpen(true)}
          title={
            unsubscribeInfo.httpsUrl
              ? `ワンクリック配信停止 (RFC 8058): ${unsubscribeInfo.httpsUrl}`
              : 'ワンクリック配信停止 (RFC 8058)'
          }
        >
          <span className={styles.unsubscribeIcon}>
            <PromoBubbleIcon size={13} />
          </span>
          <span>配信停止</span>
        </button>
      )}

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

        <div className={styles.unsubscribeBody}>
          <p>配信停止の自動実行機能は未実装です。</p>

          {detail.rawAllHeaders == null ? (
            <div className={styles.notice}>
              ヘッダー情報を読み込み中です...
            </div>
          ) : unsubscribeInfo.httpsUrl || mailtoAddress ? (
            <>
              <div className={styles.method}>
                方式:{' '}
                <span className={styles.methodName}>
                  {unsubscribeInfo.isOneClickSupported
                    ? 'ワンクリック配信停止 (RFC 8058)'
                    : 'List-Unsubscribe (RFC 2369)'}
                </span>
              </div>

              {unsubscribeInfo.httpsUrl && (
                <div className={styles.target}>
                  <span className={styles.targetLabel}>
                    連携先 URL
                  </span>
                  <div className={styles.targetValue}>
                    {unsubscribeInfo.httpsUrl}
                  </div>
                </div>
              )}

              {!unsubscribeInfo.httpsUrl && mailtoAddress && (
                <div className={styles.target}>
                  <span className={styles.targetLabel}>
                    連携先メールアドレス
                  </span>
                  <div className={styles.targetValue}>
                    {mailtoAddress}
                  </div>
                </div>
              )}
            </>
          ) : (
            <div className={styles.notice}>
              ヘッダーから連携先の URL・メールアドレスを取得できませんでした。
            </div>
          )}
        </div>

        <div className="modal-footer">
          <button
            type="button"
            className={`btn btn-secondary ${styles.closeButton}`}
            onClick={() => setIsUnsubscribeModalOpen(false)}
          >
            閉じる
          </button>
        </div>
      </Modal>
    </div>
  );
}

