'use client';

import React from 'react';
import {
  MailDetail,
  DomainInfo,
  isBeforeDmarcSupport,
  getAvatarAuthClass,
  getAuthIcon,
  getEmailAvatarColors,
  getSenderAvatarKind,
  formatFullSender,
  formatEmailAddressAscii,
} from '../../types/mail';
import { SenderAvatarIcon } from '../common/MailIcons';
import { DomainAuthSection } from './DomainAuthSection';

export interface DetailSenderBoxProps {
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

export function DetailSenderBox({
  detail,
  isSentOrDraft,
  shouldShowDomainAge,
  authDomainLoading,
  authDomainInfo,
  isMobile = false,
  aiAnalysisEnabled = false,
  aiAnalysisLoading = false,
  onAnalyzeWithAi,
}: DetailSenderBoxProps) {
  const showUserIcon =
    isSentOrDraft ||
    detail.authResult?.dmarc?.status?.toLowerCase() === 'pass' ||
    (isBeforeDmarcSupport(detail.sentDate) &&
      (!detail.authResult?.dmarc?.status ||
        detail.authResult.dmarc.status.toLowerCase() === 'none'));

  const hasBimi = !isSentOrDraft && Boolean(detail.bimiLogoUrl);
  const avatarAddress = isSentOrDraft
    ? (detail.to && detail.to !== '(不明)' ? detail.to : null)
    : (detail.fromHeader?.address || detail.from);
  const avatarColors = showUserIcon ? getEmailAvatarColors(avatarAddress) : undefined;

  return (
    <div className={isMobile ? 'detail-sender-box mobile-sender-box' : 'detail-sender-box'}>
      {isMobile ? (
        <div className="detail-sender-avatar-wrap">
          {hasBimi ? (
            <div className="detail-logo-wrapper detail-logo-bimi" key={`${detail.uid}-${detail.bimiLogoUrl}`}>
              <img
                className="detail-bimi-img"
                src={detail.bimiLogoUrl!}
                alt="Logo"
                onError={(e) => {
                  const wrapper = (e.target as HTMLElement).parentElement;
                  if (wrapper) {
                    wrapper.style.display = 'none';
                    const fallback = wrapper.nextElementSibling as HTMLElement | null;
                    if (fallback) fallback.style.display = 'flex';
                  }
                }}
              />
            </div>
          ) : null}
          <div
            className={`detail-avatar ${
              isSentOrDraft
                ? 'avatar-default'
                : getAvatarAuthClass(detail.authResult?.dmarc?.status, detail.sentDate)
            }`}
            style={{
              display: hasBimi ? 'none' : 'flex',
              ...avatarColors,
            }}
          >
            {showUserIcon ? (
              <SenderAvatarIcon kind={getSenderAvatarKind(avatarAddress)} size={20} />
            ) : (
              <span>{getAuthIcon(detail.authResult?.dmarc?.status, detail.sentDate)}</span>
            )}
          </div>
        </div>
      ) : (
        <div
          className={hasBimi ? 'detail-logo-wrapper detail-logo-bimi' : 'detail-logo-wrapper'}
          title={hasBimi ? '認証ブランドロゴ (BIMI)' : ''}
        >
          {hasBimi ? (
            <img
              key={`${detail.uid}-${detail.bimiLogoUrl}`}
              className="detail-bimi-img"
              src={detail.bimiLogoUrl!}
              alt="Logo"
              onError={(e) => {
                (e.target as HTMLElement).style.display = 'none';
                const fallback = (e.target as HTMLElement).nextElementSibling as HTMLElement;
                if (fallback) fallback.style.display = 'flex';
              }}
            />
          ) : null}
          <div
            className={
              isSentOrDraft
                ? 'avatar-default'
                : getAvatarAuthClass(detail.authResult?.dmarc?.status, detail.sentDate)
            }
            style={{
              display: hasBimi ? 'none' : 'flex',
              ...avatarColors,
            }}
          >
            {showUserIcon ? (
              <SenderAvatarIcon kind={getSenderAvatarKind(avatarAddress)} size={22} />
            ) : (
              <span>{getAuthIcon(detail.authResult?.dmarc?.status, detail.sentDate)}</span>
            )}
          </div>
        </div>
      )}

      <div className="detail-sender-content">
        <div className="detail-sender-from">
          {isMobile ? (
            isSentOrDraft && (
              <>
                <strong className="sender-from-label">宛先:</strong>{' '}
              </>
            )
          ) : (
            <>
              <strong className="sender-from-label">
                {isSentOrDraft ? '宛先:' : '差出人:'}
              </strong>{' '}
            </>
          )}
          {isSentOrDraft ? (
            <span className="sender-from-val">
              {detail.to && detail.to !== '(不明)' ? detail.to : '(未指定)'}
            </span>
          ) : detail.fromHeader ? (
            <span className="sender-from-val" title={isMobile ? formatFullSender(detail) : undefined}>
              {detail.fromHeader.name &&
                (!isMobile || detail.fromHeader.name.trim()) &&
                detail.fromHeader.name !== detail.fromHeader.address && (
                  <strong className="from-header-name">{detail.fromHeader.name} </strong>
                )}
              <span className="from-header-address">
                &lt;{formatEmailAddressAscii(detail.fromHeader.address)}&gt;
              </span>
            </span>
          ) : (
            <span className="sender-from-val" title={isMobile ? formatFullSender(detail) : undefined}>
              {formatEmailAddressAscii(detail.from)}
            </span>
          )}
        </div>

        <DomainAuthSection
          detail={detail}
          isSentOrDraft={isSentOrDraft}
          shouldShowDomainAge={shouldShowDomainAge}
          authDomainLoading={authDomainLoading}
          authDomainInfo={authDomainInfo}
          isMobile={isMobile}
          aiAnalysisEnabled={aiAnalysisEnabled}
          aiAnalysisLoading={aiAnalysisLoading}
          onAnalyzeWithAi={onAnalyzeWithAi}
        />
      </div>
    </div>
  );
}
