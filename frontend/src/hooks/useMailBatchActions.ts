'use client';

import React, { useRef, useCallback } from 'react';
import {
  FolderInfo,
  MailSummary,
  MailDetail,
  DispatchResult,
  isSentOrDraftsFolder,
  isTrashFolder,
  formatFolderDisplayName,
} from '../types/mail';
import { useBatchPipeline } from './useBatchPipeline';
import { useSingleActionQueue } from './useSingleActionQueue';
import { useOptimisticMailList } from './useOptimisticMailList';
import { useMailFlagAndSeenActions } from './useMailFlagAndSeenActions';
import { useFolderBulkActions } from './useFolderBulkActions';
import { applyDispatchFolderCounts } from '../utils/folderCountHelpers';

const SINGLE_ACTION_DEBOUNCE_MS = 600;

export interface UseMailBatchActionsOptions {
  authFetch: (input: RequestInfo | URL, init?: RequestInit, label?: string) => Promise<Response>;
  showToast: (message: string, type?: 'info' | 'success' | 'warning' | 'error') => void;
  folders: FolderInfo[];
  setFolders: React.Dispatch<React.SetStateAction<FolderInfo[]>>;
  currentFolder: string;
  currentPage: number;
  pageSize: number;
  totalMessages: number;
  setTotalMessages: React.Dispatch<React.SetStateAction<number>>;
  checkedUids: Set<number>;
  setCheckedUids: React.Dispatch<React.SetStateAction<Set<number>>>;
  emails: MailSummary[];
  setEmails: React.Dispatch<React.SetStateAction<MailSummary[]>>;
  detail: MailDetail | null;
  setDetail: React.Dispatch<React.SetStateAction<MailDetail | null>>;
  setSelectedUid: React.Dispatch<React.SetStateAction<number | null>>;
  viewMode: 'list' | 'detail';
  setViewMode: React.Dispatch<React.SetStateAction<'list' | 'detail'>>;
  emailsRef: React.MutableRefObject<MailSummary[]>;
  prefetchedEmailsRef: React.MutableRefObject<MailSummary[]>;
  removedUidsRef: React.MutableRefObject<Set<number>>;
  selectedUidRef: React.MutableRefObject<number | null>;
  mailDetailCacheRef: React.MutableRefObject<Map<number, MailDetail>>;
  clearDetailFetchTimer: () => void;
  trackMovePromise: <T>(promise: Promise<T>) => Promise<T>;
  selectEmail: (uid: number, folder?: string, replaceHistory?: boolean, deferDetailFetch?: boolean) => void;
  loadEmails: (folder?: string, page?: number, refresh?: boolean) => Promise<void>;
  loadFolders: () => Promise<void>;
  loadFolderCounts: (_isPolling?: boolean, forceNewMailCheck?: boolean) => Promise<void>;
}

/**
 * メール一覧・詳細に対する単発/一括アクション（スター、既読/未読、削除、移動、振り分け、
 * フォルダー全件操作）と楽観的 UI 更新・プリフェッチ補充を管理するフック。
 */
export function useMailBatchActions({
  authFetch,
  showToast,
  folders,
  setFolders,
  currentFolder,
  currentPage,
  pageSize,
  totalMessages,
  setTotalMessages,
  checkedUids,
  setCheckedUids,
  emails,
  setEmails,
  detail,
  setDetail,
  setSelectedUid,
  viewMode,
  setViewMode,
  emailsRef,
  prefetchedEmailsRef,
  removedUidsRef,
  selectedUidRef,
  mailDetailCacheRef,
  clearDetailFetchTimer,
  trackMovePromise,
  selectEmail,
  loadEmails,
  loadFolders,
  loadFolderCounts,
}: UseMailBatchActionsOptions) {
  const callbacksRef = useRef({
    selectEmail,
    loadEmails,
    loadFolders,
    loadFolderCounts,
  });
  callbacksRef.current = {
    selectEmail,
    loadEmails,
    loadFolders,
    loadFolderCounts,
  };

  const {
    batchModalConfig,
    setBatchModalConfig,
    executeBatchPipeline: runBatchPipeline,
  } = useBatchPipeline();

  const {
    pendingDeleteRef,
    pendingMoveRef,
    pendingDispatchRef,
    flushPendingDeletes,
    flushPendingMoves,
    flushPendingDispatches,
    flushPendingSingleActions,
  } = useSingleActionQueue({
    authFetch,
    currentPage,
    showToast,
    trackMovePromise,
    onDispatchSuccess: (sourceFolder: string, data: DispatchResult, unreadUids: number[]) => {
      const results = Array.isArray(data.results) ? data.results : [];
      const movedItems = results.filter((r) => r.status === 'MOVED' && r.targetFolder);
      const skippedItems = results.filter((r) => r.status === 'SKIPPED');

      if (movedItems.length > 0) {
        const unreadSet = new Set(unreadUids);
        const unreadRemoved = movedItems.filter((r) => unreadSet.has(r.uid)).length;
        const unreadByTarget: Record<string, number> = {};
        for (const item of movedItems) {
          if (item.targetFolder && unreadSet.has(item.uid)) {
            unreadByTarget[item.targetFolder] = (unreadByTarget[item.targetFolder] || 0) + 1;
          }
        }
        const destCounts = data.destinations || {};
        setFolders((fPrev) =>
          applyDispatchFolderCounts(
            fPrev,
            sourceFolder,
            movedItems.length,
            unreadRemoved,
            destCounts,
            unreadByTarget
          )
        );
      }

      if (skippedItems.length > 0 && movedItems.length === 0) {
        showToast('メールは現在のフォルダーと同じためスキップされました', 'info');
        callbacksRef.current.loadEmails(sourceFolder, currentPage, false);
      } else if (movedItems.length === 1) {
        const destName = movedItems[0].targetFolder ? formatFolderDisplayName(movedItems[0].targetFolder) : 'アーカイブ';
        showToast(`1通のメールを「${destName}」へ振り分けました`, 'success');
      } else if (movedItems.length > 1) {
        showToast(`${movedItems.length}通のメールを振り分けました`, 'success');
      }
      if (skippedItems.length > 0 && movedItems.length > 0) {
        callbacksRef.current.loadEmails(sourceFolder, currentPage, false);
      }
    },
    onFlushError: (folder: string, page: number) => {
      callbacksRef.current.loadEmails(folder, page);
      callbacksRef.current.loadFolderCounts();
    },
  });

  const flushPendingMoveAndDispatch = useCallback(async () => {
    if (pendingMoveRef.current) {
      await flushPendingMoves();
    }
    if (pendingDispatchRef.current) {
      await flushPendingDispatches();
    }
  }, [flushPendingMoves, flushPendingDispatches, pendingMoveRef, pendingDispatchRef]);

  const executeBatchPipeline = useCallback(
    async (options: Omit<Parameters<typeof runBatchPipeline>[0], 'beforeStart'>) => {
      await runBatchPipeline({
        ...options,
        beforeStart: flushPendingSingleActions,
      });
    },
    [flushPendingSingleActions, runBatchPipeline]
  );

  // 先読み済みキャッシュ（prefetchedEmailsRef）から最大 targetSize (50) 件になるようリストを即時補充する共通ヘルパー
  const {
    replenishFromPrefetch,
    applyOptimisticMailRemoval,
    reloadCurrentFolderIfLowBuffer,
  } = useOptimisticMailList({
    currentFolder,
    currentPage,
    pageSize,
    totalMessages,
    setTotalMessages,
    setCheckedUids,
    setEmails,
    detail,
    setDetail,
    setSelectedUid,
    viewMode,
    setViewMode,
    emailsRef,
    prefetchedEmailsRef,
    removedUidsRef,
    selectedUidRef,
    mailDetailCacheRef,
    clearDetailFetchTimer,
    callbacksRef,
  });

  const {
    toggleFlagged,
    markCheckedAsSeen,
    handleMarkFolderSeen,
  } = useMailFlagAndSeenActions({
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
  });

  async function handleDeleteEmails(uids?: number[], folder: string = currentFolder) {
    const targetUids = uids && uids.length > 0 ? uids : Array.from(checkedUids);
    if (!targetUids || targetUids.length === 0) return;

    const folderInfo = folders.find((f) => f.fullName === folder);
    const isTrash = isTrashFolder(folder, folderInfo?.role);

    const executeDelete = async (targets: number[]) => {
      if (targets.length === 1 && !isTrash) {
        const unreadCountDiff = applyOptimisticMailRemoval(targets, folder);
        setFolders((fPrev) =>
          fPrev.map((f) => {
            if (f.fullName !== folder) return f;
            const newMsgCount = f.messageCount != null ? Math.max(0, f.messageCount - 1) : null;
            const newUnreadCount = f.unreadCount != null ? Math.max(0, f.unreadCount - unreadCountDiff) : f.unreadCount;
            return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount };
          })
        );

        if (pendingDeleteRef.current && pendingDeleteRef.current.folder !== folder) {
          await flushPendingDeletes();
        }
        if (!pendingDeleteRef.current) {
          pendingDeleteRef.current = {
            folder,
            uids: [],
            isTrash,
            timer: null,
          };
        }
        for (const id of targets) {
          if (!pendingDeleteRef.current.uids.includes(id)) {
            pendingDeleteRef.current.uids.push(id);
          }
        }
        if (pendingDeleteRef.current.timer) {
          clearTimeout(pendingDeleteRef.current.timer);
        }
        pendingDeleteRef.current.timer = setTimeout(async () => {
          await flushPendingDeletes();
          reloadCurrentFolderIfLowBuffer(folder);
        }, SINGLE_ACTION_DEBOUNCE_MS);
        return;
      }

      await executeBatchPipeline({
        targets,
        processingTitle: isTrash ? 'メールを完全削除中' : 'メールをごみ箱へ移動中',
        completedTitle: isTrash ? '完全削除完了' : '削除完了',
        defaultDestinationName: isTrash ? undefined : 'ごみ箱',
        onAfterAll: async () => {
          await callbacksRef.current.loadFolderCounts();
          reloadCurrentFolderIfLowBuffer(folder);
        },
        processChunk: async (chunk) => {
          const unreadCountDiff = applyOptimisticMailRemoval(chunk, folder);
          setFolders((fPrev) =>
            fPrev.map((f) => {
              if (f.fullName !== folder) return f;
              const newMsgCount = f.messageCount != null ? Math.max(0, f.messageCount - chunk.length) : null;
              const newUnreadCount = f.unreadCount != null ? Math.max(0, f.unreadCount - unreadCountDiff) : f.unreadCount;
              return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount };
            })
          );
          const res = await authFetch('/api/messages/batch-delete', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ folder, uids: chunk }),
          });
          return { movedCount: res.ok ? chunk.length : 0 };
        },
      });
    };

    if (targetUids.length === 1 && !isTrash) {
      await executeDelete(targetUids);
    } else {
      setBatchModalConfig({
        isOpen: true,
        phase: 'confirm',
        title: isTrash ? 'メールの完全削除' : 'メールの削除',
        confirmMessage: isTrash
          ? `選択した ${targetUids.length} 件のメールを完全に削除しますか？\n※この操作は元に戻せません。`
          : `選択した ${targetUids.length} 件のメールをごみ箱へ移動しますか？`,
        confirmLabel: isTrash ? '完全に削除' : '削除する',
        isDanger: true,
        onConfirm: () => {
          executeDelete(targetUids);
        },
        onCancel: () => setBatchModalConfig(null),
      });
    }
  }

  async function handleMoveEmails(
    targetFolder: string,
    uids?: number[],
    sourceFolder: string = currentFolder
  ) {
    const targetUids = uids && uids.length > 0 ? uids : Array.from(checkedUids);
    if (!targetUids || targetUids.length === 0 || !targetFolder || targetFolder === sourceFolder) return;

    const sourceFolderInfo = folders.find((f) => f.fullName === sourceFolder);
    const destFolderInfo = folders.find((f) => f.fullName === targetFolder);
    if (
      isSentOrDraftsFolder(sourceFolder, sourceFolderInfo?.role) ||
      isSentOrDraftsFolder(targetFolder, destFolderInfo?.role)
    ) {
      showToast('送信済みおよび下書きフォルダーとの間では移動できません', 'warning');
      return;
    }

    const destDisplayName = formatFolderDisplayName(targetFolder, destFolderInfo?.role);

    const executeMove = async (targets: number[]) => {
      if (targets.length === 1) {
        const unreadCountDiff = applyOptimisticMailRemoval(targets, sourceFolder);
        setFolders((fPrev) =>
          fPrev.map((f) => {
            if (f.fullName === sourceFolder) {
              const newMsgCount = f.messageCount != null ? Math.max(0, f.messageCount - 1) : null;
              const newUnreadCount = f.unreadCount != null ? Math.max(0, f.unreadCount - unreadCountDiff) : f.unreadCount;
              return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount };
            }
            if (f.fullName === targetFolder) {
              const newMsgCount = f.messageCount != null ? f.messageCount + 1 : null;
              const newUnreadCount = f.unreadCount != null ? f.unreadCount + unreadCountDiff : f.unreadCount;
              const newUidNext = f.uidNext != null ? f.uidNext + 1 : f.uidNext;
              return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount, uidNext: newUidNext };
            }
            return f;
          })
        );

        if (
          pendingMoveRef.current &&
          (pendingMoveRef.current.sourceFolder !== sourceFolder ||
            pendingMoveRef.current.targetFolder !== targetFolder)
        ) {
          await flushPendingMoves();
        }
        if (!pendingMoveRef.current) {
          pendingMoveRef.current = {
            sourceFolder,
            targetFolder,
            destDisplayName,
            uids: [],
            timer: null,
          };
        }
        for (const id of targets) {
          if (!pendingMoveRef.current.uids.includes(id)) {
            pendingMoveRef.current.uids.push(id);
          }
        }
        if (pendingMoveRef.current.timer) {
          clearTimeout(pendingMoveRef.current.timer);
        }
        pendingMoveRef.current.timer = setTimeout(async () => {
          await flushPendingMoves();
          reloadCurrentFolderIfLowBuffer(sourceFolder);
        }, SINGLE_ACTION_DEBOUNCE_MS);
        return;
      }

      await executeBatchPipeline({
        targets,
        processingTitle: `「${destDisplayName}」へメールを移動中`,
        completedTitle: '移動完了',
        defaultDestinationName: destDisplayName,
        onAfterAll: async () => {
          await callbacksRef.current.loadFolderCounts();
          reloadCurrentFolderIfLowBuffer(sourceFolder);
        },
        processChunk: async (chunk) => {
          const unreadCountDiff = applyOptimisticMailRemoval(chunk, sourceFolder);
          setFolders((fPrev) =>
            fPrev.map((f) => {
              if (f.fullName === sourceFolder) {
                const newMsgCount = f.messageCount != null ? Math.max(0, f.messageCount - chunk.length) : null;
                const newUnreadCount = f.unreadCount != null ? Math.max(0, f.unreadCount - unreadCountDiff) : f.unreadCount;
                return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount };
              }
              if (f.fullName === targetFolder) {
                const newMsgCount = f.messageCount != null ? f.messageCount + chunk.length : null;
                const newUnreadCount = f.unreadCount != null ? f.unreadCount + unreadCountDiff : f.unreadCount;
                const newUidNext = f.uidNext != null ? f.uidNext + chunk.length : f.uidNext;
                return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount, uidNext: newUidNext };
              }
              return f;
            })
          );
          return await trackMovePromise(
            (async () => {
              const res = await authFetch('/api/messages/batch-move', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                  folder: sourceFolder,
                  targetFolder: targetFolder,
                  uids: chunk,
                }),
              });
              if (res.ok) {
                await res.json().catch(() => ({}));
              }
              return { movedCount: res.ok ? chunk.length : 0 };
            })()
          );
        },
      });
    };

    await executeMove(targetUids);
  }

  async function handleDispatchEmails(uids?: number[], sourceFolder: string = currentFolder) {
    const targetUids = uids && uids.length > 0 ? uids : Array.from(checkedUids);
    if (!targetUids || targetUids.length === 0) return;

    const sourceFolderInfo = folders.find((f) => f.fullName === sourceFolder);
    if (
      isSentOrDraftsFolder(sourceFolder, sourceFolderInfo?.role) ||
      isTrashFolder(sourceFolder, sourceFolderInfo?.role)
    ) {
      showToast('送信済み、下書き、ごみ箱フォルダーのメールは振り分けできません', 'warning');
      return;
    }

    const applyDispatchResultToUi = (data: DispatchResult) => {
      const movedUids: number[] = [];
      const unreadByTarget: Record<string, number> = {};
      if (Array.isArray(data.results)) {
        for (const item of data.results) {
          if (item.status === 'MOVED' && item.targetFolder) {
            movedUids.push(item.uid);
            const mailItem = emailsRef.current.find((e) => e.uid === item.uid);
            if (mailItem && !mailItem.seen) {
              unreadByTarget[item.targetFolder] = (unreadByTarget[item.targetFolder] || 0) + 1;
            }
          }
        }
      }
      if (movedUids.length > 0) {
        const unreadCountDiff = applyOptimisticMailRemoval(movedUids, sourceFolder);
        const destCounts = data.destinations || {};
        setFolders((fPrev) =>
          fPrev.map((f) => {
            if (f.fullName === sourceFolder) {
              const newMsgCount = f.messageCount != null ? Math.max(0, f.messageCount - movedUids.length) : null;
              const newUnreadCount = f.unreadCount != null ? Math.max(0, f.unreadCount - unreadCountDiff) : f.unreadCount;
              return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount };
            }
            const addedCount = destCounts[f.fullName];
            if (addedCount && addedCount > 0) {
              const addedUnread = unreadByTarget[f.fullName] || 0;
              const newMsgCount = f.messageCount != null ? f.messageCount + addedCount : null;
              const newUnreadCount = f.unreadCount != null ? f.unreadCount + addedUnread : f.unreadCount;
              const newUidNext = f.uidNext != null ? f.uidNext + addedCount : f.uidNext;
              return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount, uidNext: newUidNext };
            }
            return f;
          })
        );
      }
    };

    const executeDispatch = async (targets: number[]) => {
      if (targets.length === 1) {
        const targetMail = emailsRef.current.find((e) => e.uid === targets[0]);
        const isUnread = targetMail ? !targetMail.seen : false;
        applyOptimisticMailRemoval(targets, sourceFolder);

        if (pendingDispatchRef.current && pendingDispatchRef.current.sourceFolder !== sourceFolder) {
          await flushPendingDispatches();
        }
        if (!pendingDispatchRef.current) {
          pendingDispatchRef.current = {
            sourceFolder,
            uids: [],
            unreadUids: [],
            timer: null,
          };
        }
        for (const id of targets) {
          if (!pendingDispatchRef.current.uids.includes(id)) {
            pendingDispatchRef.current.uids.push(id);
            if (isUnread) {
              pendingDispatchRef.current.unreadUids.push(id);
            }
          }
        }
        if (pendingDispatchRef.current.timer) {
          clearTimeout(pendingDispatchRef.current.timer);
        }
        pendingDispatchRef.current.timer = setTimeout(async () => {
          await flushPendingDispatches();
          reloadCurrentFolderIfLowBuffer(sourceFolder);
        }, SINGLE_ACTION_DEBOUNCE_MS);
        return;
      }

      await executeBatchPipeline({
        targets,
        processingTitle: '選択メールを振り分け中',
        completedTitle: '振り分け完了',
        onAfterAll: async () => {
          await callbacksRef.current.loadFolderCounts();
          reloadCurrentFolderIfLowBuffer(sourceFolder);
        },
        processChunk: async (chunk) => {
          return await trackMovePromise(
            (async () => {
              const res = await authFetch('/api/messages/batch-dispatch', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ folder: sourceFolder, uids: chunk }),
              });
              if (res.ok) {
                const data: DispatchResult = await res.json();
                applyDispatchResultToUi(data);
                return {
                  movedCount: data.movedCount,
                  skippedCount: data.skippedCount,
                  destinations: data.destinations,
                };
              }
              return {
                movedCount: 0,
                skippedCount: chunk.length,
              };
            })()
          );
        },
      });
    };

    if (targetUids.length === 1) {
      await executeDispatch(targetUids);
    } else {
      setBatchModalConfig({
        isOpen: true,
        phase: 'confirm',
        title: 'メールの振り分け',
        confirmMessage: `選択した ${targetUids.length} 件のメールをルールに基づいて振り分けしますか？`,
        confirmLabel: '振り分ける',
        onConfirm: () => {
          executeDispatch(targetUids);
        },
        onCancel: () => setBatchModalConfig(null),
      });
    }
  }

  const {
    handleBatchDispatchAll,
    handleEmptyFolderAll,
  } = useFolderBulkActions({
    authFetch,
    showToast,
    folders,
    currentFolder,
    totalMessages,
    setBatchModalConfig,
    executeBatchPipeline,
    trackMovePromise,
    callbacksRef,
  });

  const deleteCheckedEmails = (folder: string = currentFolder) => handleDeleteEmails(undefined, folder);
  const deleteEmail = (uid: number, folder: string = currentFolder) => handleDeleteEmails([uid], folder);
  const moveEmails = (uids: number[], sourceFolder: string = currentFolder, targetFolder?: string) =>
    handleMoveEmails(targetFolder || '', uids, sourceFolder);

  return {
    batchModalConfig,
    setBatchModalConfig,
    flushPendingSingleActions,
    flushPendingMoveAndDispatch,
    replenishFromPrefetch,
    toggleFlagged,
    markCheckedAsSeen,
    handleMarkFolderSeen,
    handleDeleteEmails,
    handleMoveEmails,
    handleDispatchEmails,
    handleBatchDispatchAll,
    handleEmptyFolderAll,
    deleteCheckedEmails,
    deleteEmail,
    moveEmails,
  };
}
