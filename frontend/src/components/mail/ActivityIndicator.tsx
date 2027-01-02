import React from 'react';
import type { MailViewerState } from '../../hooks/useMailViewer';
import styles from './ActivityIndicator.module.css';

export interface ActivityIndicatorProps {
  viewer: MailViewerState;
}

/** 画面の左下に、続いている通信だけを小さく知らせる表示 */
export function ActivityIndicator({ viewer }: ActivityIndicatorProps) {
  // 一覧の中に「読み込み中」と出ている間は、重ねて知らせない
  if (viewer.emailsLoading) return null;
  const message = viewer.emailsStreaming
    ? `${viewer.emails.length}件取得済み...`
    : viewer.backgroundStatus;
  if (!message) return null;

  return (
    <div className={styles.indicator}>
      <span className="spinner-small" />
      <span>{message}</span>
    </div>
  );
}
