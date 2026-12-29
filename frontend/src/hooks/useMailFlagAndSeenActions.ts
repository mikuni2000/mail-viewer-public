import React, { useRef } from 'react';
import {
  FolderInfo,
  MailDetail,
  MailSummary,
  formatFolderDisplayName,
} from '../types/mail';
import { apiErrorMessage } from '../api/client';
import { getFetchErrorMessage } from '../utils/networkActivity';
import { batchApi } from '../api/mailService';
import { detailCache } from '../api/detailCache';

export interface UseMailFlagAndSeenActionsOptions {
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
  callbacksRef: React.RefObject<{
    loadEmails: (folder?: string, page?: number, refresh?: boolean) => Promise<void>;
    loadFolderCounts: (isPolling?: boolean, isBackground?: boolean) => Promise<void>;
  }>;
}

export function useMailFlagAndSeenActions({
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
  callbacksRef,
}: UseMailFlagAndSeenActionsOptions) {
  const currentFolderRef = useRef(currentFolder);
  currentFolderRef.current = currentFolder;
  const currentPageRef = useRef(currentPage);
  currentPageRef.current = currentPage;

  async function toggleFlagged(uid: number, folder: string = currentFolder) {
    const currentMail = emails.find((e) => e.uid === uid);
    const currentFlagged = detail?.uid === uid ? Boolean(detail.flagged) : Boolean(currentMail?.flagged);
    const newFlagged = !currentFlagged;

    setEmails((prev) => prev.map((e) => (e.uid === uid ? { ...e, flagged: newFlagged } : e)));
    setDetail((prev) => (prev && prev.uid === uid ? { ...prev, flagged: newFlagged } : prev));
    detailCache.patch(uid, { flagged: newFlagged });

    const rollback = () => {
      setEmails((prev) => prev.map((e) => (e.uid === uid ? { ...e, flagged: currentFlagged } : e)));
      setDetail((prev) => (prev && prev.uid === uid ? { ...prev, flagged: currentFlagged } : prev));
      detailCache.patch(uid, { flagged: currentFlagged });
    };

    try {
      const { response } = await batchApi.setFlagged(folder, [uid], newFlagged);
      if (!response.ok) rollback();
    } catch (err) {
      rollback();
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
      prev && prev.folder === folder && targetSet.has(prev.uid)
        ? { ...prev, seen: targetSeen }
        : prev
    );
    targetSet.forEach((uid) => detailCache.patch(uid, { seen: targetSeen }, folder));

    const countDiff = targetSeen ? -targetsToUpdate.length : targetsToUpdate.length;
    setFolders((fPrev) =>
      fPrev.map((f) => {
        if (f.fullName !== folder || f.unreadCount == null) return f;
        return { ...f, unreadCount: Math.max(0, f.unreadCount + countDiff) };
      })
    );

    const recover = () => {
      setDetail((prev) =>
        prev && prev.folder === folder && targetSet.has(prev.uid)
          ? { ...prev, seen: !targetSeen }
          : prev
      );
      targetSet.forEach((uid) => detailCache.patch(uid, { seen: !targetSeen }, folder));
      if (currentFolderRef.current === folder) {
        void callbacksRef.current.loadEmails(folder, currentPageRef.current);
      }
      void callbacksRef.current.loadFolderCounts();
    };

    try {
      const { error, response } = await batchApi.setSeen(folder, targetSeen, {
        uids: targetsToUpdate,
      });
      if (!response.ok) {
        recover();
        showToast(
          apiErrorMessage(error, '既読状態の更新に失敗しました', response.status),
          'error'
        );
      }
    } catch (err) {
      recover();
      showToast(getFetchErrorMessage(err, '既読状態の更新に失敗しました'), 'error');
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
      detailCache.patchAll({ seen: targetSeen });
    }

    setFolders((fPrev) =>
      fPrev.map((f) => {
        if (f.fullName !== folder) return f;
        const newUnread = targetSeen ? 0 : f.messageCount;
        return { ...f, unreadCount: newUnread };
      })
    );

    try {
      const { response } = await batchApi.setSeen(folder, targetSeen, { all: true });
      if (!response.ok) throw new Error('一括更新に失敗しました');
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
