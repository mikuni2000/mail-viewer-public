'use client';

import React from 'react';
import {
  FolderInfo,
  MailDetail,
  MailSummary,
  formatFolderDisplayName,
} from '../types/mail';
import { getFetchErrorMessage } from '../utils/networkActivity';

export interface UseMailFlagAndSeenActionsOptions {
  authFetch: (input: RequestInfo | URL, init?: RequestInit, label?: string) => Promise<Response>;
  showToast: (message: string, type?: 'info' | 'success' | 'warning' | 'error') => void;
  folders: FolderInfo[];
  setFolders: React.Dispatch<React.SetStateAction<FolderInfo[]>>;
  currentFolder: string;
  currentPage: number;
  totalMessages: number;
  checkedUids: Set<number>;
  emails: MailSummary[];
  setEmails: React.Dispatch<React.SetStateAction<MailSummary[]>>;
  detail: MailDetail | null;
  setDetail: React.Dispatch<React.SetStateAction<MailDetail | null>>;
  mailDetailCacheRef: React.MutableRefObject<Map<number, MailDetail>>;
  callbacksRef: React.MutableRefObject<{
    loadEmails: (folder?: string, page?: number, refresh?: boolean) => Promise<void>;
    loadFolderCounts: (_isPolling?: boolean, forceNewMailCheck?: boolean) => Promise<void>;
  }>;
}

export function useMailFlagAndSeenActions({
  authFetch,
  showToast,
  folders,
  setFolders,
  currentFolder,
  currentPage,
  totalMessages,
  checkedUids,
  emails,
  setEmails,
  detail,
  setDetail,
  mailDetailCacheRef,
  callbacksRef,
}: UseMailFlagAndSeenActionsOptions) {
  async function toggleFlagged(uid: number, folder: string = currentFolder) {
    const currentMail = emails.find((e) => e.uid === uid);
    const currentFlagged = detail?.uid === uid ? Boolean(detail.flagged) : Boolean(currentMail?.flagged);
    const newFlagged = !currentFlagged;

    setEmails((prev) => prev.map((e) => (e.uid === uid ? { ...e, flagged: newFlagged } : e)));
    setDetail((prev) => (prev && prev.uid === uid ? { ...prev, flagged: newFlagged } : prev));
    const cached = mailDetailCacheRef.current.get(uid);
    if (cached) {
      cached.flagged = newFlagged;
    }

    try {
      const res = await authFetch('/api/messages/batch-flagged', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ folder, uids: [uid], flagged: newFlagged }),
      });
      if (!res.ok) {
        setEmails((prev) => prev.map((e) => (e.uid === uid ? { ...e, flagged: currentFlagged } : e)));
        setDetail((prev) => (prev && prev.uid === uid ? { ...prev, flagged: currentFlagged } : prev));
        if (cached) {
          cached.flagged = currentFlagged;
        }
      }
    } catch (err) {
      setEmails((prev) => prev.map((e) => (e.uid === uid ? { ...e, flagged: currentFlagged } : e)));
      setDetail((prev) => (prev && prev.uid === uid ? { ...prev, flagged: currentFlagged } : prev));
      if (cached) {
        cached.flagged = currentFlagged;
      }
      showToast(getFetchErrorMessage(err, 'スター状態の更新に失敗しました'), 'error');
    }
  }

  async function markCheckedAsSeen(targetSeen: boolean, folder: string = currentFolder) {
    if (checkedUids.size === 0) return;
    const targetUids = Array.from(checkedUids);

    const targetsToUpdate = targetUids.filter((uid) => {
      const mail = emails.find((e) => e.uid === uid);
      return mail && mail.seen !== targetSeen;
    });

    if (targetsToUpdate.length === 0) return;

    const targetSet = new Set(targetsToUpdate);
    setEmails((prev) =>
      prev.map((e) => (targetSet.has(e.uid) ? { ...e, seen: targetSeen } : e))
    );
    setDetail((prev) =>
      prev && targetSet.has(prev.uid) ? { ...prev, seen: targetSeen } : prev
    );
    targetSet.forEach((uid) => {
      const cached = mailDetailCacheRef.current.get(uid);
      if (cached) cached.seen = targetSeen;
    });

    const countDiff = targetSeen ? -targetsToUpdate.length : targetsToUpdate.length;
    setFolders((fPrev) =>
      fPrev.map((f) => {
        if (f.fullName !== folder || f.unreadCount == null) return f;
        return { ...f, unreadCount: Math.max(0, f.unreadCount + countDiff) };
      })
    );

    try {
      await authFetch('/api/messages/batch-seen', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ folder, uids: targetsToUpdate, seen: targetSeen }),
      });
    } catch (err) {
      console.error('Failed to batch update seen status:', err);
    }
  }

  async function handleMarkFolderSeen(targetSeen: boolean, folder: string = currentFolder) {
    const folderInfo = folders.find((f) => f.fullName === folder);
    const unreadCount = folderInfo?.unreadCount ?? 0;
    const totalCount = folderInfo?.messageCount ?? totalMessages;

    if (totalCount <= 0) {
      showToast('フォルダー内にメールがありません', 'info');
      return;
    }
    if (targetSeen && unreadCount === 0) {
      showToast('未読メールはありません', 'info');
      return;
    }

    const displayName = formatFolderDisplayName(folder, folderInfo?.role);
    const confirmMessage = targetSeen
      ? `「${displayName}」内のすべてのメール（未読 ${unreadCount} 件）を既読にしますか？`
      : `「${displayName}」内のすべてのメール（約 ${totalCount} 件）を未読にしますか？`;

    if (!window.confirm(confirmMessage)) {
      return;
    }

    if (folder === currentFolder) {
      setEmails((prev) => prev.map((e) => ({ ...e, seen: targetSeen })));
      setDetail((prev) => (prev ? { ...prev, seen: targetSeen } : prev));
      mailDetailCacheRef.current.forEach((cached) => {
        cached.seen = targetSeen;
      });
    }

    setFolders((fPrev) =>
      fPrev.map((f) => {
        if (f.fullName !== folder) return f;
        const newUnread = targetSeen ? 0 : f.messageCount;
        return { ...f, unreadCount: newUnread };
      })
    );

    try {
      const res = await authFetch('/api/messages/batch-seen', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ folder, all: true, seen: targetSeen }),
      });
      if (!res.ok) throw new Error('一括更新に失敗しました');
      showToast(
        targetSeen
          ? `「${displayName}」のメールをすべて既読にしました`
          : `「${displayName}」のメールをすべて未読にしました`,
        'success'
      );
      callbacksRef.current.loadFolderCounts();
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : '一括更新に失敗しました', 'error');
      callbacksRef.current.loadEmails(currentFolder, currentPage);
      callbacksRef.current.loadFolderCounts();
    }
  }

  return {
    toggleFlagged,
    markCheckedAsSeen,
    handleMarkFolderSeen,
  };
}
