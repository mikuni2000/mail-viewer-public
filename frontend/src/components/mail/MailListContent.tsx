'use client';

import React from 'react';
import {
  MailSummary,
  getMailDateDisplay,
  formatShortListDate,
  formatSender,
  formatFullSender,
  formatRecipient,
  formatFullRecipient,
  formatFolderDisplayName,
  getAuthBgClass,
} from '../../types/mail';
import { AvatarCheckbox } from '../common/AvatarCheckbox';
import { StarIcon } from '../common/StarIcon';
import { DispatchIcon, PaperclipIcon, PromoBubbleIcon } from '../common/MailIcons';
import { BottomPaginationBar } from './BottomPaginationBar';
import { AiScoreBars } from './AiScoreBadges';

export interface MailListContentProps {
  isMobile?: boolean;
  emails: MailSummary[];
  emailsLoading: boolean;
  emailsStreaming: boolean;
  emailsError: string;
  activeQuery: string;
  activeTarget: string;
  checkedUids: Set<number>;
  selectedUid?: number | null;
  isSentOrDraft: boolean;
  currentFolder: string;
  currentPage: number;
  totalPages: number;
  totalMessages?: number;
  hasPrevious: boolean;
  hasNext: boolean;
  onMailClick: (uid: number, e?: React.MouseEvent) => void;
  onMailContextMenu: (uid: number, e: React.MouseEvent) => void;
  onToggleCheck: (uid: number, e: React.MouseEvent) => void;
  onToggleFlagged: (uid: number, folder: string) => void;
  onGoToPage: (page: number) => void;
}

export function MailListContent({
  isMobile = false,
  emails,
  emailsLoading,
  emailsStreaming,
  emailsError,
  activeQuery,
  activeTarget,
  checkedUids,
  selectedUid = null,
  isSentOrDraft,
  currentFolder,
  currentPage,
  totalPages,
  totalMessages = 0,
  hasPrevious,
  hasNext,
  onMailClick,
  onMailContextMenu,
  onToggleCheck,
  onToggleFlagged,
  onGoToPage,
}: MailListContentProps) {
  if (emailsLoading) {
    return (
      <div
        style={{
          padding: isMobile ? '40px 16px' : '24px',
          textAlign: 'center',
          color: 'var(--text-muted)',
        }}
      >
        {activeQuery && activeTarget === 'body'
          ? '本文を検索中...（メール数に応じて数十秒〜1分程度かかる場合があります）'
          : isMobile
            ? 'メールを読み込み中...'
            : 'メールを取得中...'}
      </div>
    );
  }

  if (emailsError) {
    return (
      <div style={{ padding: isMobile ? '24px 16px' : '24px', color: '#ef4444' }}>
        エラー: {emailsError}
      </div>
    );
  }

  if (emails.length === 0) {
    return (
      <div
        style={{
          padding: isMobile ? '40px 16px' : '24px',
          textAlign: 'center',
          color: 'var(--text-muted)',
        }}
      >
        メールはありません
      </div>
    );
  }

  return (
    <>
      {emails.map((mail) => {
        const isChecked = checkedUids.has(mail.uid);
        const isActive = !isMobile && selectedUid === mail.uid;
        const authBg = isSentOrDraft ? '' : getAuthBgClass(mail.authStatus, mail.sentDate);
        const dateInfo = getMailDateDisplay(
          isSentOrDraft,
          mail.sentDate,
          mail.receivedDate,
          mail.internalDate
        );

        return (
          <div
            key={mail.uid}
            className={`${isMobile ? 'mobile-mail-card' : 'mail-item'} ${
              mail.seen ? '' : 'unread'
            } ${isActive ? 'active' : ''} ${isChecked ? 'checked' : ''} ${authBg}`}
            data-mail-uid={!isMobile ? mail.uid : undefined}
            onClick={(e) => onMailClick(mail.uid, isMobile ? undefined : e)}
            onContextMenu={(e) => onMailContextMenu(mail.uid, e)}
          >
            <AvatarCheckbox
              mail={mail}
              isChecked={isChecked}
              isSentOrDraft={isSentOrDraft}
              onToggleCheck={onToggleCheck}
              showBimiTitle={!isMobile}
            />

            <div className={isMobile ? 'mobile-mail-content' : 'mail-item-body'}>
              <div className={isMobile ? 'mobile-card-row1' : 'mail-item-header'}>
                <span
                  className={isMobile ? 'mobile-from' : 'mail-from'}
                  title={
                    isSentOrDraft
                      ? formatFullRecipient(mail.to)
                      : formatFullSender(mail)
                  }
                >
                  {isSentOrDraft ? formatRecipient(mail.to) : formatSender(mail.from)}
                </span>
                <span
                  className={isMobile ? 'mobile-date' : 'mail-date'}
                  title={dateInfo.formattedMainDate}
                >
                  {formatShortListDate(dateInfo.mainDate)}
                  <span
                    className="mail-cache-mark"
                    style={{ visibility: mail.fromCache ? 'visible' : 'hidden' }}
                    aria-hidden={!mail.fromCache}
                  >
                    *
                  </span>
                </span>
              </div>
              <div className={isMobile ? 'mobile-subject-row' : 'mail-subject-row'}>
                <span
                  className={isMobile ? 'mobile-subject' : 'mail-subject'}
                  title={mail.subject}
                >
                  {mail.subject || '(題名なし)'}
                </span>
                {mail.hasAttachment && (
                  <span className="mail-attachment-icon" title="添付ファイルあり">
                    <PaperclipIcon size={14} />
                  </span>
                )}
                {!isSentOrDraft && mail.aiAnalysisSummary && (
                  <AiScoreBars summary={mail.aiAnalysisSummary} />
                )}
                {!isSentOrDraft && (mail.hasOneClickUnsubscribe || mail.sortTargetFolder) && (
                  <span className="mail-subject-badges">
                    {mail.hasOneClickUnsubscribe && (
                      <span
                        className="mail-unsubscribe-icon"
                        title="広告・メルマガ (ワンクリック配信停止対応 / RFC 8058)"
                        aria-label="広告・メルマガ (ワンクリック配信停止対応)"
                      >
                        <PromoBubbleIcon size={14} />
                      </span>
                    )}
                    {mail.sortTargetFolder && (
                      <span
                        className="mail-sort-match-icon"
                        title={`振り分け対象: ${formatFolderDisplayName(mail.sortTargetFolder)}`}
                        aria-label={`振り分け対象: ${formatFolderDisplayName(mail.sortTargetFolder)}`}
                      >
                        <DispatchIcon size={14} />
                      </span>
                    )}
                  </span>
                )}
                <button
                  type="button"
                  className={`star-btn list-star-btn ${mail.flagged ? 'flagged' : ''}`}
                  onClick={(e) => {
                    e.stopPropagation();
                    onToggleFlagged(mail.uid, currentFolder);
                  }}
                  title={mail.flagged ? 'フラグを外す' : 'フラグをつける'}
                  aria-label={mail.flagged ? 'フラグを外す' : 'フラグをつける'}
                >
                  <StarIcon flagged={Boolean(mail.flagged)} size={15} />
                </button>
              </div>
            </div>
          </div>
        );
      })}

      {!emailsLoading && !emailsStreaming && (
        <BottomPaginationBar
          currentPage={currentPage}
          totalPages={totalPages}
          totalMessages={totalMessages}
          hasPrevious={hasPrevious}
          hasNext={hasNext}
          emailsLoading={emailsLoading}
          emailsStreaming={emailsStreaming}
          onGoToPage={onGoToPage}
        />
      )}
    </>
  );
}
