import React from 'react';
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
} from '../../types/mail';
import { AiScoreBadges } from './AiScoreBadges';

export interface DomainAuthSectionProps {
  detail: MailDetail;
  isSentOrDraft: boolean;
  shouldShowDomainAge: boolean;
  authDomainLoading: boolean;
  authDomainInfo: DomainInfo | null;
  isMobile?: boolean;
}

export function DomainAuthSection({
  detail,
  isSentOrDraft,
  shouldShowDomainAge,
  authDomainLoading,
  authDomainInfo,
  isMobile = false,
}: DomainAuthSectionProps) {
  if (isSentOrDraft) {
    return null;
  }

  const dmarcStatus = detail.authResult?.dmarc?.status?.trim();
  const normalizedStatus = dmarcStatus ? dmarcStatus.toLowerCase() : '';

  const receivedDate = getReceivedDate(detail);
  // 境界日より前に受信した未検証メール（未検出またはnone）の場合はドメイン認証バッジ自体は非表示
  const hideAuthBadge =
    isBeforeDmarcSupport(receivedDate) && (!dmarcStatus || normalizedStatus === 'none');

  if (hideAuthBadge && !detail.aiAnalysisSummary) {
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
    </div>
  );
}

