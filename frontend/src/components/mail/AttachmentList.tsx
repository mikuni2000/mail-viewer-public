import React from 'react';
import { formatFileSize, MailDetail } from '../../types/mail';
import { PaperclipIcon } from '../common/MailIcons';
import styles from './AttachmentList.module.css';

export interface AttachmentListProps {
  uid: number;
  folder: string;
  attachments?: MailDetail['attachments'] | null;
  variant?: 'pc' | 'mobile';
}

/**
 * メール詳細画面の添付ファイル一覧（PC版・モバイル版共通）。
 */
export function AttachmentList({
  uid,
  folder,
  attachments,
  variant = 'pc',
}: AttachmentListProps) {
  if (!attachments || attachments.length === 0) return null;

  const isMobile = variant === 'mobile';

  return (
    <div className={isMobile ? 'mobile-attachments-box' : 'attachments-area'}>
      <strong className={isMobile ? 'mobile-attachments-title' : 'attachments-title'}>
        <PaperclipIcon size={15} className={styles.titleIcon} />
        添付ファイル ({attachments.length}件):
      </strong>
      <div className={isMobile ? 'mobile-attachment-pills' : 'attachments-grid'}>
        {attachments.map((att) => (
          <a
            key={att.index}
            href={`/api/messages/${uid}/attachments/${att.index}?folder=${encodeURIComponent(folder)}`}
            download={att.fileName}
            className={isMobile ? 'mobile-attachment-pill' : 'attachment-pill'}
            title={`${att.fileName} をダウンロード`}
          >
            <span className="attachment-pill-icon">
              <PaperclipIcon size={14} />
            </span>
            <span className={isMobile ? 'mobile-attachment-name' : 'attachment-pill-name'}>
              {att.fileName}
            </span>
            {att.size !== undefined && att.size !== null && att.size >= 0 && (
              <span className={isMobile ? 'mobile-attachment-size' : 'attachment-pill-size'}>
                ({formatFileSize(att.size)})
              </span>
            )}
            <span className="attachment-pill-dl-icon" aria-hidden="true">
              ⬇
            </span>
          </a>
        ))}
      </div>
    </div>
  );
}
