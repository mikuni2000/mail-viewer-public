import React from 'react';
import { FolderInfo, QuotaInfo, formatFileSize } from '../../types/mail';
import styles from './AccountUsage.module.css';

export interface AccountUsageProps {
  quota: QuotaInfo | null;
  folders: FolderInfo[];
}

/** 選択中のアカウントの使用容量（上限に近づくと色を変える）と、全フォルダーの総メール数 */
export function AccountUsage({ quota, folders }: AccountUsageProps) {
  const hasCounts = folders.some((f) => f.messageCount != null);
  if (!quota?.supported && !hasCounts) return null;

  const totalMessages = folders.reduce((sum, f) => sum + (f.messageCount ?? 0), 0);
  const usagePercent = quota?.usagePercent ?? 0;
  const levelClass =
    usagePercent >= 90 ? styles.critical : usagePercent >= 75 ? styles.warning : '';

  return (
    <span className={styles.usage}>
      {quota?.supported && (
        <span title="メールボックスの使用容量" className={`${styles.quota} ${levelClass}`}>
          <span className={styles.track}>
            <span
              className={styles.fill}
              style={{ width: `${Math.min(100, Math.max(0, usagePercent))}%` }}
            />
          </span>
          <span>
            {formatFileSize(quota.usageKb * 1024)} / {formatFileSize(quota.limitKb * 1024)} ({usagePercent}%)
          </span>
        </span>
      )}
      {hasCounts && (
        <span title="全フォルダーのメール総数">{totalMessages.toLocaleString()}件</span>
      )}
    </span>
  );
}
