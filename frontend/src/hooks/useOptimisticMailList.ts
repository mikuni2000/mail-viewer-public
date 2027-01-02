import React, { useRef } from 'react';
import { MailDetail, MailSummary } from '../types/mail';
import { detailCache } from '../api/detailCache';
import { PASSING_DETAIL_FETCH_DELAY_MS } from './useMailDetail';

export interface UseOptimisticMailListOptions {
  currentFolder: string;
  currentPage: number;
  pageSize: number;
  totalMessages: number;
  setTotalMessages: React.Dispatch<React.SetStateAction<number>>;
  setCheckedUids: React.Dispatch<React.SetStateAction<Set<number>>>;
  setEmails: React.Dispatch<React.SetStateAction<MailSummary[]>>;
  detail: MailDetail | null;
  viewMode: 'list' | 'detail';
  setViewMode: React.Dispatch<React.SetStateAction<'list' | 'detail'>>;
  emailsRef: React.RefObject<MailSummary[]>;
  prefetchedEmailsRef: React.RefObject<MailSummary[]>;
  removedUidsRef: React.RefObject<Set<number>>;
  selectedUidRef: React.RefObject<number | null>;
  clearSelectionState: () => void;
  callbacksRef: React.RefObject<{
    selectEmail: (uid: number, folder?: string, replaceHistory?: boolean, detailFetchDelayMs?: number) => void;
    loadEmails: (folder?: string, page?: number, refresh?: boolean) => Promise<void>;
  }>;
}

export function useOptimisticMailList({
  currentFolder,
  currentPage,
  pageSize,
  totalMessages,
  setTotalMessages,
  setCheckedUids,
  setEmails,
  detail,
  viewMode,
  setViewMode,
  emailsRef,
  prefetchedEmailsRef,
  removedUidsRef,
  selectedUidRef,
  clearSelectionState,
  callbacksRef,
}: UseOptimisticMailListOptions) {
  // 遅れて動く処理からも、描画前の楽観更新を含む最新の総数を参照できるようにする
  const totalMessagesRef = useRef(totalMessages);
  totalMessagesRef.current = totalMessages;

  function replenishFromPrefetch(baseList: MailSummary[], targetSize: number = pageSize || 50): MailSummary[] {
    const existingUids = new Set(baseList.map((e) => e.uid));
    const replenished = [...baseList];
    while (replenished.length < targetSize && prefetchedEmailsRef.current.length > 0) {
      const nextItem = prefetchedEmailsRef.current.shift()!;
      if (!existingUids.has(nextItem.uid) && !removedUidsRef.current.has(nextItem.uid)) {
        replenished.push(nextItem);
        existingUids.add(nextItem.uid);
      }
    }
    return replenished;
  }

  /** closeAtEnd: 表示中のメールより後ろがなくなったとき、手前のメールへ戻らず詳細を閉じる */
  function applyOptimisticMailRemoval(
    targets: number[],
    folder: string,
    closeAtEnd: boolean = false
  ): number {
    const targetSet = new Set(targets);
    targets.forEach((uid) => removedUidsRef.current.add(uid));

    const currentList = emailsRef.current;
    let unreadCountDiff = 0;
    targets.forEach((uid) => {
      const m = currentList.find((e) => e.uid === uid);
      if (m && !m.seen) unreadCountDiff++;
    });

    prefetchedEmailsRef.current = prefetchedEmailsRef.current.filter(
      (e) => !targetSet.has(e.uid)
    );

    const remaining = currentList.filter((e) => !targetSet.has(e.uid));
    const replenished = replenishFromPrefetch(remaining, pageSize || 50);
    emailsRef.current = replenished;
    setEmails(replenished);

    const viewingUid = selectedUidRef.current ?? detail?.uid ?? null;
    if (viewingUid != null && targetSet.has(viewingUid)) {
      const currentIndex = currentList.findIndex((e) => e.uid === viewingUid);
      let nextUid: number | null = null;
      if (currentIndex !== -1 && replenished.length > 0) {
        let survivingBefore = 0;
        for (let i = 0; i < currentIndex; i++) {
          if (!targetSet.has(currentList[i].uid)) {
            survivingBefore++;
          }
        }
        if (survivingBefore < replenished.length) {
          nextUid = replenished[survivingBefore].uid;
        } else if (!closeAtEnd) {
          nextUid = replenished[replenished.length - 1].uid;
        }
      }
      if (nextUid != null) {
        callbacksRef.current.selectEmail(nextUid, folder, true, PASSING_DETAIL_FETCH_DELAY_MS);
      } else {
        clearSelectionState();
        if (viewMode === 'detail') setViewMode('list');
      }
    }

    setCheckedUids((prev) => {
      const next = new Set(prev);
      targets.forEach((id) => next.delete(id));
      return next;
    });
    detailCache.remove(targets);
    totalMessagesRef.current = Math.max(0, totalMessagesRef.current - targets.length);
    setTotalMessages((prev) => Math.max(0, prev - targets.length));

    return unreadCountDiff;
  }

  function reloadCurrentFolderIfLowBuffer(sourceFolder: string) {
    if (sourceFolder !== currentFolder) return;
    const totalBuffered = emailsRef.current.length + prefetchedEmailsRef.current.length;
    if (totalBuffered < pageSize && totalMessagesRef.current > emailsRef.current.length) {
      callbacksRef.current.loadEmails(sourceFolder, currentPage);
    }
  }

  return {
    replenishFromPrefetch,
    applyOptimisticMailRemoval,
    reloadCurrentFolderIfLowBuffer,
  };
}
