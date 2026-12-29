import React from 'react';
import {
  MailDetail,
  DomainInfo,
  getReceivedDate,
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
import styles from './DetailSenderBox.module.css';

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
  const receivedDate = getReceivedDate(detail);
  const showUserIcon =
    isSentOrDraft ||
    detail.authResult?.dmarc?.status?.toLowerCase() === 'pass' ||
    (isBeforeDmarcSupport(receivedDate) &&
      (!detail.authResult?.dmarc?.status ||
        detail.authResult.dmarc.status.toLowerCase() === 'none'));

  const hasBimi = !isSentOrDraft && Boolean(detail.bimiLogoUrl);
  const avatarAddress = isSentOrDraft
    ? (detail.to && detail.to !== '(不明)' ? detail.to : null)
    : (detail.fromHeader?.address || detail.from);
  const avatarColors = showUserIcon ? getEmailAvatarColors(avatarAddress) : undefined;
  const authAvatarClass = isSentOrDraft
    ? 'avatar-default'
    : getAvatarAuthClass(detail.authResult?.dmarc?.status, receivedDate);
  // ロゴの読み込みに失敗すると onError が style.display を直接書き換えて代替アバターを表示する。
  // 書き換えた値が次のメールに残らないよう、key でメールごとに要素を作り直す。
  const avatarClass = `${authAvatarClass} ${hasBimi ? styles.bimiFallback : ''}`;
  const logoKey = `${detail.uid}-${detail.bimiLogoUrl}`;

  return (
    <div className={isMobile ? 'detail-sender-box mobile-sender-box' : 'detail-sender-box'}>
      {isMobile ? (
        <div className="detail-sender-avatar-wrap">
          {hasBimi ? (
            <div className="detail-logo-wrapper detail-logo-bimi" key={logoKey}>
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
            key={`avatar-${logoKey}`}
            className={`detail-avatar ${avatarClass}`}
            style={avatarColors}
          >
            {showUserIcon ? (
              <SenderAvatarIcon kind={getSenderAvatarKind(avatarAddress)} size={20} />
            ) : (
              <span>{getAuthIcon(detail.authResult?.dmarc?.status, receivedDate)}</span>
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
              key={logoKey}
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
            key={`avatar-${logoKey}`}
            className={avatarClass}
            style={avatarColors}
          >
            {showUserIcon ? (
              <SenderAvatarIcon kind={getSenderAvatarKind(avatarAddress)} size={22} />
            ) : (
              <span>{getAuthIcon(detail.authResult?.dmarc?.status, receivedDate)}</span>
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
