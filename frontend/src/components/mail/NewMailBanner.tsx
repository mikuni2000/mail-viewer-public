import React from 'react';
import { NewMailNotice } from '../../types/mail';
import { BellIcon } from '../common/MailIcons';
import styles from './NewMailBanner.module.css';

export interface NewMailBannerProps {
  notice: NewMailNotice | null;
  onShow: () => void;
  onDismiss: () => void;
}

/** 受信箱の新着を、操作を止めずに知らせる帯 */
export function NewMailBanner({ notice, onShow, onDismiss }: NewMailBannerProps) {
  if (!notice) return null;

  return (
    <div className={styles.banner} role="status">
      <BellIcon size={15} className={styles.icon} />
      <span className={styles.text}>
        {notice.isListed
          ? `前回の確認の後に、未読が ${notice.count} 件届いています`
          : `新着メールが ${notice.count} 件あります`}
      </span>
      {!notice.isListed && (
        <button type="button" className={`btn-page ${styles.showButton}`} onClick={onShow}>
          表示
        </button>
      )}
      <button
        type="button"
        className={styles.closeButton}
        onClick={onDismiss}
        title="閉じる"
        aria-label="新着の知らせを閉じる"
      >
        ✕
      </button>
    </div>
  );
}
