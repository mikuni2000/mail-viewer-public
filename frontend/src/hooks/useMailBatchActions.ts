import React, { useRef, useCallback } from 'react';
import {
  FolderInfo,
  MailSummary,
  MailDetail,
  DispatchResult,
  canMoveBetweenFolders,
  isSentFolder,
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
  staysOnDispatch,
  toDispatchOptions,
} from '../utils/dispatchOptions';
import { applyMoveFolderCounts, countUnreadByTarget } from '../utils/folderCountHelpers';

export const DISPATCH_STAY_MESSAGE = '振り分け先が今のフォルダーのため、移動しませんでした';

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
  viewMode: 'list' | 'detail';
  setViewMode: React.Dispatch<React.SetStateAction<'list' | 'detail'>>;
  emailsRef: React.RefObject<MailSummary[]>;
  prefetchedEmailsRef: React.RefObject<MailSummary[]>;
  removedUidsRef: React.RefObject<Set<number>>;
  selectedUidRef: React.RefObject<number | null>;
  clearSelectionState: () => void;
  trackMovePromise: <T>(promise: Promise<T>) => Promise<T>;
  selectEmail: (uid: number, folder?: string, replaceHistory?: boolean, detailFetchDelayMs?: number) => void;
  loadEmails: (folder?: string, page?: number, refresh?: boolean) => Promise<void>;
  loadFolders: () => Promise<void>;
  loadFolderCounts: (isPolling?: boolean, isBackground?: boolean) => Promise<void>;
  backToList: () => void;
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
  viewMode,
  setViewMode,
  emailsRef,
  prefetchedEmailsRef,
  removedUidsRef,
  selectedUidRef,
  clearSelectionState,
  trackMovePromise,
  selectEmail,
  loadEmails,
  loadFolders,
  loadFolderCounts,
  backToList,
}: UseMailBatchActionsOptions) {
  // 応答を待ったあとの処理からも、最新の一覧・フォルダーを使う関数を呼べるようにする
  const callbacks = {
    selectEmail,
    loadEmails,
    loadFolders,
    loadFolderCounts,
    backToList,
    applyQueuedDispatchResult,
  };
  const callbacksRef = useRef(callbacks);
  callbacksRef.current = callbacks;

  const {
    batchModalConfig,
    setBatchModalConfig,
    executeBatchPipeline: runBatchPipeline,
  } = useBatchPipeline();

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
    viewMode,
    setViewMode,
    emailsRef,
    prefetchedEmailsRef,
    removedUidsRef,
    selectedUidRef,
      clearSelectionState,
    callbacksRef,
  });

  const { enqueueSingleAction, flushPendingSingleActions } = useSingleActionQueue({
    showToast,
    trackMovePromise,
    onSent: reloadCurrentFolderIfLowBuffer,
    onError: (folder) => {
      if (folder === currentFolder) void callbacksRef.current.loadEmails(folder, currentPage);
      void callbacksRef.current.loadFolderCounts();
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

  /** 応答を待たずに、一覧から消してフォルダーの件数を移す。消した未読の件数を返す */
  function removeOptimistically(
    uids: number[],
    sourceFolder: string,
    { targetFolder, closeAtEnd }: { targetFolder?: string; closeAtEnd?: boolean } = {}
  ): number {
    const unreadRemoved = applyOptimisticMailRemoval(uids, sourceFolder, closeAtEnd);
    setFolders((prev) =>
      applyMoveFolderCounts(
        prev,
        sourceFolder,
        uids.length,
        unreadRemoved,
        targetFolder ? { [targetFolder]: uids.length } : {},
        targetFolder ? { [targetFolder]: unreadRemoved } : {}
      )
    );
    return unreadRemoved;
  }

  async function handleDeleteEmails(
    uids?: number[],
    folder: string = currentFolder,
    options: { closeAtEnd?: boolean; silentSuccess?: boolean } = {}
  ) {
    const targetUids = uids && uids.length > 0 ? uids : Array.from(checkedUids);
    if (!targetUids || targetUids.length === 0) return;

    const folderInfo = folders.find((f) => f.fullName === folder);
    if (isTrashFolder(folder, folderInfo?.role)) return;

    const executeDelete = async (targets: number[]) => {
      if (targets.length === 1) {
        const unreadRemoved = removeOptimistically(targets, folder, {
          closeAtEnd: options.closeAtEnd,
        });
        enqueueSingleAction(
          {
            key: `delete:${folder}`,
            folder,
            send: async (uids) => {
              unwrap(await batchApi.delete(folder, uids), 'メールの削除に失敗しました');
              return { message: `${uids.length}通のメールをごみ箱へ移動しました`, type: 'success' };
            },
          },
          targets[0],
          unreadRemoved > 0,
          Boolean(options.silentSuccess)
        );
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
          removeOptimistically(chunk, folder);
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
    if (!canMoveBetweenFolders(sourceFolderInfo?.role, destFolderInfo?.role)) {
      if (isSentOrDraftsFolder(sourceFolder, sourceFolderInfo?.role)) {
        showToast('送信済みおよび下書きフォルダーのメールは移動できません', 'warning');
      } else if (isSentFolder(targetFolder, destFolderInfo?.role)) {
        showToast('送信済みフォルダーへはごみ箱からのみ移動できます', 'warning');
      } else {
        showToast('下書きフォルダーへは移動できません', 'warning');
      }
      return;
    }

    const destDisplayName = formatFolderDisplayName(targetFolder, destFolderInfo?.role);

    const executeMove = async (targets: number[]) => {
      if (targets.length === 1) {
        const unreadRemoved = removeOptimistically(targets, sourceFolder, { targetFolder });
        enqueueSingleAction(
          {
            key: `move:${sourceFolder}:${targetFolder}`,
            folder: sourceFolder,
            send: async (uids) => {
              unwrap(await batchApi.move(sourceFolder, targetFolder, uids), 'メールの移動に失敗しました');
              return {
                message: `${uids.length}通のメールを「${destDisplayName}」へ移動しました`,
                type: 'success',
              };
            },
          },
          targets[0],
          unreadRemoved > 0
        );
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
          removeOptimistically(chunk, sourceFolder, { targetFolder });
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

  function applyDispatchResultToUi(data: DispatchResult, sourceFolder: string) {
    const movedUids = (data.results ?? []).filter((r) => r.status === 'MOVED').map((r) => r.uid);
    if (movedUids.length === 0) return;

    const unreadUids = new Set(emailsRef.current.filter((e) => !e.seen).map((e) => e.uid));
    const unreadRemoved = applyOptimisticMailRemoval(movedUids, sourceFolder);
    setFolders((prev) =>
      applyMoveFolderCounts(
        prev,
        sourceFolder,
        movedUids.length,
        unreadRemoved,
        data.destinations ?? {},
        countUnreadByTarget(data, unreadUids)
      )
    );
  }

  /** まとめて送った 1 件ずつの振り分けの結果を反映する。一覧からは送る前に消えている */
  function applyQueuedDispatchResult(
    data: DispatchResult,
    folder: string,
    unreadUids: ReadonlySet<number>
  ): string {
    const destinations = data.destinations ?? {};
    setFolders((prev) =>
      applyMoveFolderCounts(prev, folder, 0, 0, destinations, countUnreadByTarget(data, unreadUids))
    );

    const names = Object.keys(destinations);
    const hasStayed = data.results?.some((r) => r.status !== 'MOVED');
    if (hasStayed && folder === currentFolder) {
      // 一覧を読み込んだあとに設定が変わり、動かなかったメールを一覧に戻す
      void callbacksRef.current.loadEmails(folder, currentPage);
    }
    // 振り分け先のフォルダーは、なければサーバーが作る
    if (hasStayed || names.some((name) => !folders.some((f) => f.fullName === name))) {
      void callbacksRef.current.loadFolderCounts();
    }
    if (names.length === 0) {
      return hasStayed ? DISPATCH_STAY_MESSAGE : 'メールが見つからないため、振り分けませんでした';
    }
    const labels = names.map(
      (name) => `「${formatFolderDisplayName(name, folders.find((f) => f.fullName === name)?.role)}」`
    );
    return `${data.movedCount}通のメールを${labels.join('')}へ振り分けました`;
  }

  /** 1 件を確認なしで振り分ける。一覧からすぐに消し、動かないメールなら false を返す */
  function dispatchSingleEmail(
    uid: number,
    folder: string,
    options: { closeAtEnd?: boolean; silentSuccess?: boolean } = {}
  ): boolean {
    const mail = emailsRef.current.find((e) => e.uid === uid);
    if (mail && staysOnDispatch(mail, folder, folders)) {
      showToast(DISPATCH_STAY_MESSAGE, 'info');
      return false;
    }

    const unreadRemoved = removeOptimistically([uid], folder, {
      closeAtEnd: options.closeAtEnd,
    });
    enqueueSingleAction(
      {
        key: `dispatch:${folder}`,
        folder,
        send: async (uids, unreadUids) => {
          // 1 件ずつ見たうえでの操作なので、フラグ付きでも振り分ける
          const data = unwrap(
            await batchApi.dispatch(folder, uids, { includeFlagged: true }),
            '振り分け処理に失敗しました'
          );
          return {
            message: callbacksRef.current.applyQueuedDispatchResult(data, folder, unreadUids),
            type: data.movedCount > 0 ? 'success' : 'info',
          };
        },
      },
      uid,
      unreadRemoved > 0,
      Boolean(options.silentSuccess)
    );
    return true;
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

    if (targetUids.length === 1) {
      dispatchSingleEmail(targetUids[0], sourceFolder);
      return;
    }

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
              applyDispatchResultToUi(data, sourceFolder);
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
      showSortRuleLink: true,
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
    emailsRef,
    selectedUidRef,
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
    replenishFromPrefetch,
    toggleFlagged,
    markCheckedAsSeen,
    handleMarkFolderSeen,
    handleDeleteEmails,
    handleMoveEmails,
    handleDispatchEmails,
    dispatchSingleEmail,
    handleBatchDispatchAll,
    handleEmptyFolderAll,
    deleteCheckedEmails,
    deleteEmail,
    moveEmails,
  };
}
