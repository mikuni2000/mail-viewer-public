import { NewMailNotice } from '../types/mail';

const DESKTOP_NOTIFICATION_STORAGE_KEY = 'mail_viewer_desktop_notification_enabled';

/**
 * ブラウザが Notifications API をサポートしているかを返す。
 */
export function isDesktopNotificationSupported(): boolean {
  return typeof window !== 'undefined' && 'Notification' in window;
}

/**
 * localStorage に保存されたデスクトップ通知の有効/無効設定を取得する。
 */
export function getDesktopNotificationEnabled(): boolean {
  if (typeof window === 'undefined') return false;
  try {
    return window.localStorage.getItem(DESKTOP_NOTIFICATION_STORAGE_KEY) === 'true';
  } catch {
    return false;
  }
}

/**
 * デスクトップ通知の有効/無効設定を localStorage に保存する。
 */
export function setDesktopNotificationEnabled(enabled: boolean): void {
  if (typeof window === 'undefined') return;
  try {
    if (enabled) {
      window.localStorage.setItem(DESKTOP_NOTIFICATION_STORAGE_KEY, 'true');
    } else {
      window.localStorage.removeItem(DESKTOP_NOTIFICATION_STORAGE_KEY);
    }
  } catch {
    // ストレージ制限時は無視
  }
}

/**
 * ブラウザの通知許可を要求し、最終的な権限状態を返す。
 */
export async function requestDesktopNotificationPermission(): Promise<NotificationPermission | 'unsupported'> {
  if (!isDesktopNotificationSupported()) {
    return 'unsupported';
  }
  if (Notification.permission === 'granted' || Notification.permission === 'denied') {
    return Notification.permission;
  }
  try {
    return await Notification.requestPermission();
  } catch {
    return Notification.permission;
  }
}

/**
 * 新着メール検知時にデスクトップ通知を表示する（許可済みかつ非表示タブ時向け）。
 */
export function showNewMailDesktopNotification(notice: NewMailNotice): void {
  if (!isDesktopNotificationSupported() || Notification.permission !== 'granted') {
    return;
  }

  const folderSummaries = (notice.folders || []).map((f) =>
    f.recentCount && f.recentCount > 0
      ? `${f.displayName} (${f.recentCount}件)`
      : f.displayName
  );
  const body =
    folderSummaries.length > 0
      ? `${folderSummaries.join('、')} に新着メールがあります`
      : '新着メールが届きました';

  try {
    const notification = new Notification('新着メール', {
      body,
      tag: 'mail-viewer-new-mail',
    });
    notification.onclick = () => {
      try {
        window.focus();
        notification.close();
      } catch {
        // 無視
      }
    };
  } catch {
    // 一部モバイルブラウザ等でのコンストラクタ例外を無視
  }
}
