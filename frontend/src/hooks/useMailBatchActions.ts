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
import { unwrap } from '../api/client';
import { batchApi } from '../api/mailService';
import {
  dispatchConfirmOptions,
  DispatchOptions,
  dispatchUnsetNote,
  toDispatchOptions,
} from '../utils/dispatchOptions';
import { applyDispatchFolderCounts } from '../utils/folderCountHelpers';

const SINGLE_ACTION_DEBOUNCE_MS = 600;

export interface UseMailBatchActionsOptions {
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
  emailsRef: React.RefObject<MailSummary[]>;
  prefetchedEmailsRef: React.RefObject<MailSummary[]>;
  removedUidsRef: React.RefObject<Set<number>>;
  selectedUidRef: React.RefObject<number | null>;
  clearDetailFetchTimer: () => void;
  trackMovePromise: <T>(promise: Promise<T>) => Promise<T>;
  selectEmail: (uid: number, folder?: string, replaceHistory?: boolean, detailFetchDelayMs?: number) => void;
  loadEmails: (folder?: string, page?: number, refresh?: boolean) => Promise<void>;
  loadFolders: () => Promise<void>;
  loadFolderCounts: (isPolling?: boolean, isBackground?: boolean) => Promise<void>;
}

/**
 * メール一覧・詳細に対する単発/一括アクション（スター、既読/未読、削除、移動、振り分け、
 * フォルダー全件操作）と楽観的 UI 更新・プリフェッチ補充を管理するフック。
 */
export function useMailBatchActions({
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
    flushPendingDeletes,
    flushPendingMoves,
    flushPendingSingleActions,
  } = useSingleActionQueue({
    currentPage,
    showToast,
    trackMovePromise,
    onFlushError: (folder: string, page: number) => {
      callbacksRef.current.loadEmails(folder, page);
      callbacksRef.current.loadFolderCounts();
    },
  });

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
      clearDetailFetchTimer,
    callbacksRef,
  });

  const {
    toggleFlagged,
    markCheckedAsSeen,
    handleMarkFolderSeen,
  } = useMailFlagAndSeenActions({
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
  });

  // 失敗したメールは楽観更新で一覧から消えているため、一覧を取り直して元に戻す
  async function refreshAfterBatch(folder: string, failedCount: number) {
    await callbacksRef.current.loadFolderCounts();
    if (failedCount > 0) {
      callbacksRef.current.loadEmails(folder, currentPage);
    } else {
      reloadCurrentFolderIfLowBuffer(folder);
    }
  }

  async function handleDeleteEmails(uids?: number[], folder: string = currentFolder) {
    const targetUids = uids && uids.length > 0 ? uids : Array.from(checkedUids);
    if (!targetUids || targetUids.length === 0) return;

    const folderInfo = folders.find((f) => f.fullName === folder);
    if (isTrashFolder(folder, folderInfo?.role)) return;

    const executeDelete = async (targets: number[]) => {
      if (targets.length === 1) {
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
        processingTitle: 'メールをごみ箱へ移動中',
        completedTitle: '削除完了',
        failureAction: 'ごみ箱へ移動',
        defaultDestinationName: 'ごみ箱',
        onAfterAll: (failedCount) => refreshAfterBatch(folder, failedCount),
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
          unwrap(await batchApi.delete(folder, chunk), 'メールの削除に失敗しました');
          return { movedCount: chunk.length };
        },
      });
    };

    if (targetUids.length === 1) {
      await executeDelete(targetUids);
    } else {
      setBatchModalConfig({
        isOpen: true,
        phase: 'confirm',
        title: 'メールの削除',
        confirmMessage: `選択した ${targetUids.length} 件のメールをごみ箱へ移動しますか？`,
        confirmLabel: '削除する',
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
        failureAction: '移動',
        defaultDestinationName: destDisplayName,
        onAfterAll: (failedCount) => refreshAfterBatch(sourceFolder, failedCount),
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
              unwrap(await batchApi.move(sourceFolder, targetFolder, chunk), 'メールの移動に失敗しました');
              return { movedCount: chunk.length };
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
        setFolders((fPrev) =>
          applyDispatchFolderCounts(
            fPrev,
            sourceFolder,
            movedUids.length,
            unreadCountDiff,
            data.destinations || {},
            unreadByTarget
          )
        );
      }
    };

    const executeDispatch = async (targets: number[], options: DispatchOptions) => {
      await executeBatchPipeline({
        targets,
        processingTitle: '選択メールを振り分け中',
        completedTitle: '振り分け完了',
        failureAction: '振り分け',
        onAfterAll: (failedCount) => refreshAfterBatch(sourceFolder, failedCount),
        processChunk: async (chunk) => {
          return await trackMovePromise(
            (async () => {
              const data = unwrap(await batchApi.dispatch(sourceFolder, chunk, options), '振り分け処理に失敗しました');
              applyDispatchResultToUi(data);
              return {
                movedCount: data.movedCount,
                skippedCount: data.skippedCount,
                skipReasons: data.skipReasons ?? undefined,
                destinations: data.destinations ?? undefined,
              };
            })()
          );
        },
      });
    };

    const unsetNote = dispatchUnsetNote(sourceFolder, folders);

    setBatchModalConfig({
      isOpen: true,
      phase: 'confirm',
      title: 'メールの振り分け',
      confirmMessage: unsetNote
        ? `選択した ${targetUids.length} 件のメールを振り分けますか？\n${unsetNote}`
        : `選択した ${targetUids.length} 件のメールを振り分けますか？`,
      confirmOptions: dispatchConfirmOptions(),
      confirmLabel: '振り分ける',
      onConfirm: (checkedKeys) => void executeDispatch(targetUids, toDispatchOptions(checkedKeys)),
      onCancel: () => setBatchModalConfig(null),
    });
  }

  const {
    handleBatchDispatchAll,
    handleEmptyFolderAll,
  } = useFolderBulkActions({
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
    flushPendingMoves,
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
