import React from 'react';
import {
  MailSummary,
  getReceivedDate,
  isBeforeDmarcSupport,
  getAuthIcon,
  getAvatarAuthClass,
  getEmailAvatarColors,
  getSenderAvatarKind,
} from '../../types/mail';
import { SenderAvatarIcon } from './MailIcons';

export interface AvatarCheckboxProps {
  mail: MailSummary;
  isChecked: boolean;
  isSentOrDraft: boolean;
  onToggleCheck: (uid: number, e: React.MouseEvent) => void;
  showBimiTitle?: boolean;
}

export function AvatarCheckbox({
  mail,
  isChecked,
  isSentOrDraft,
  onToggleCheck,
  showBimiTitle = false,
}: AvatarCheckboxProps) {
  const [imgError, setImgError] = React.useState(false);
  const [retryCount, setRetryCount] = React.useState(0);
  const retryTimerRef = React.useRef<ReturnType<typeof setTimeout> | null>(null);

  React.useEffect(() => {
    setImgError(false);
    setRetryCount(0);
    return () => {
      if (retryTimerRef.current) {
        clearTimeout(retryTimerRef.current);
        retryTimerRef.current = null;
      }
    };
  }, [mail.bimiLogoUrl, mail.uid]);

  const showBimi = Boolean(!isSentOrDraft && mail.bimiLogoUrl && !imgError);

  const showDefaultSvg =
    isSentOrDraft ||
    mail.authStatus?.toUpperCase() === 'PASS' ||
    (isBeforeDmarcSupport(getReceivedDate(mail)) &&
      (!mail.authStatus || mail.authStatus.toLowerCase() === 'none'));

  const avatarAddress = isSentOrDraft
    ? (mail.to && mail.to !== '(不明)' ? mail.to : null)
    : (mail.fromHeader?.address || mail.from);
  const avatarColors = showDefaultSvg ? getEmailAvatarColors(avatarAddress) : undefined;

  return (
    <div
      className={`avatar-checkbox-container ${isChecked ? 'checked' : ''}`}
      onClick={(e) => {
        e.stopPropagation();
        onToggleCheck(mail.uid, e);
      }}
      title={isChecked ? '選択を解除' : '選択'}
      role="checkbox"
      aria-checked={isChecked}
    >
      <div className="avatar-checkbox-visual">
        <div
          className={showBimi ? 'mail-avatar mail-avatar-bimi' : 'mail-avatar'}
          title={showBimiTitle && showBimi ? '認証ブランドロゴ' : undefined}
        >
          {showBimi && mail.bimiLogoUrl ? (
            <img
              key={`${mail.bimiLogoUrl}-${retryCount}`}
              className="avatar-img"
              src={mail.bimiLogoUrl}
              alt="Logo"
              loading="lazy"
              decoding="async"
              onError={() => {
                if (retryCount < 1) {
                  if (retryTimerRef.current) clearTimeout(retryTimerRef.current);
                  retryTimerRef.current = setTimeout(() => {
                    setRetryCount((prev) => prev + 1);
                  }, 1500);
                } else {
                  setImgError(true);
                }
              }}
            />
          ) : (
            <div
              className={isSentOrDraft ? 'avatar-default' : getAvatarAuthClass(mail.authStatus, getReceivedDate(mail))}
              style={avatarColors}
            >
              {showDefaultSvg ? (
                <SenderAvatarIcon kind={getSenderAvatarKind(avatarAddress)} size={18} />
              ) : (
                <span>{getAuthIcon(mail.authStatus, getReceivedDate(mail))}</span>
              )}
            </div>
          )}
        </div>
        <div className="avatar-checkbox-badge">
          <input
            type="checkbox"
            className="custom-checkbox"
            checked={isChecked}
            onChange={() => {}}
            tabIndex={-1}
          />
        </div>
      </div>
    </div>
  );
}

