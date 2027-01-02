import React from 'react';
import {
  FolderInfo,
  MailSummary,
  formatFolderDisplayName,
  isSentOrDraftsFolder,
  isTrashFolder,
} from '../types/mail';
import { unwrap } from '../api/client';
import { batchApi, fetchFolderUids } from '../api/mailService';
import { dispatchConfirmOptions, dispatchUnsetNote, toDispatchOptions } from '../utils/dispatchOptions';
import { useBatchPipeline } from './useBatchPipeline';

type BatchPipelineReturn = ReturnType<typeof useBatchPipeline>;

export interface UseFolderBulkActionsOptions {
  showToast: (message: string, type?: 'info' | 'success' | 'warning' | 'error') => void;
  folders: FolderInfo[];
  currentFolder: string;
  totalMessages: number;
  emailsRef: React.RefObject<MailSummary[]>;
  selectedUidRef: React.RefObject<number | null>;
  setBatchModalConfig: BatchPipelineReturn['setBatchModalConfig'];
  executeBatchPipeline: (
    opts: Parameters<BatchPipelineReturn['executeBatchPipeline']>[0]
  ) => Promise<void>;
  trackMovePromise: <T>(promise: Promise<T>) => Promise<T>;
  callbacksRef: React.RefObject<{
    loadEmails: (folder?: string, page?: number, refresh?: boolean) => Promise<void>;
    loadFolders: () => Promise<void>;
    loadFolderCounts: (isPolling?: boolean, isBackground?: boolean) => Promise<void>;
    backToList: () => void;
  }>;
}

export function useFolderBulkActions({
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
}: UseFolderBulkActionsOptions) {
  /** 全件操作後に一覧と件数を取り直し、開いていたメールがなくなっていたら詳細を閉じる */
  async function reloadAfterBulk(folder: string) {
    await callbacksRef.current.loadFolders();
    await callbacksRef.current.loadFolderCounts();
    await callbacksRef.current.loadEmails(folder, 1);
    const viewingUid = selectedUidRef.current;
    if (viewingUid !== null && !emailsRef.current.some((m) => m.uid === viewingUid)) {
      callbacksRef.current.backToList();
    }
  }
  async function fetchAllFolderUids(folder: string): Promise<number[] | null> {
    try {
      const allUids = await fetchFolderUids(folder);
      if (allUids.length === 0) {
        setBatchModalConfig(null);
        showToast('フォルダー内に対象メールがありません', 'info');
        return null;
      }
      return allUids;
    } catch (err: unknown) {
      setBatchModalConfig(null);
      showToast(err instanceof Error ? err.message : 'UID一覧の取得に失敗しました', 'error');
      return null;
    }
  }

  async function handleBatchDispatchAll(folder: string = currentFolder) {
    const folderInfo = folders.find((f) => f.fullName === folder);
    if (
      isSentOrDraftsFolder(folder, folderInfo?.role) ||
      isTrashFolder(folder, folderInfo?.role)
    ) {
      showToast('送信済み、下書き、ごみ箱フォルダーでは一括振り分けできません', 'warning');
      return;
    }
    const totalCount = folderInfo?.messageCount ?? totalMessages;
    if (totalCount <= 0) {
      showToast('フォルダー内にメールがありません', 'info');
      return;
    }

    const folderDisplayName = formatFolderDisplayName(folder, folderInfo?.role);
    const unsetNote = dispatchUnsetNote(folder, folders);

    setBatchModalConfig({
      isOpen: true,
      phase: 'confirm',
      title: 'フォルダー全件の振り分け',
      confirmMessage: unsetNote
        ? `「${folderDisplayName}」内のすべてのメール（約 ${totalCount} 件）を振り分けますか？\n${unsetNote}`
        : `「${folderDisplayName}」内のすべてのメール（約 ${totalCount} 件）を振り分けますか？`,
      confirmOptions: dispatchConfirmOptions(),
      showSortRuleLink: true,
      confirmLabel: '振り分ける',
      onCancel: () => setBatchModalConfig(null),
      onConfirm: async (checkedKeys) => {
        const options = toDispatchOptions(checkedKeys);
        const allUids = await fetchAllFolderUids(folder);
        if (!allUids) return;

        await executeBatchPipeline({
          targets: allUids,
          processingTitle: `「${folderDisplayName}」全件振り分け中`,
          completedTitle: 'フォルダー全件の振り分け完了',
          failureAction: '振り分け',
          onAfterAll: () => reloadAfterBulk(folder),
          processChunk: async (chunk) => {
            return await trackMovePromise(
              (async () => {
                const data = unwrap(await batchApi.dispatch(folder, chunk, options), '振り分け処理に失敗しました');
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
      },
    });
  }

  async function handleEmptyFolderAll(folder: string = currentFolder) {
    const folderInfo = folders.find((f) => f.fullName === folder);
    if (
      isSentOrDraftsFolder(folder, folderInfo?.role) ||
      isTrashFolder(folder, folderInfo?.role)
    ) {
      showToast('送信済み、下書き、ごみ箱フォルダーは空にできません', 'warning');
      return;
    }
    const totalCount = folderInfo?.messageCount ?? totalMessages;
    if (totalCount <= 0) {
      showToast('フォルダー内にメールがありません', 'info');
      return;
    }

    const folderDisplayName = formatFolderDisplayName(folder, folderInfo?.role);

    setBatchModalConfig({
      isOpen: true,
      phase: 'confirm',
      title: 'フォルダーを空にする',
      confirmMessage: `「${folderDisplayName}」内のすべてのメール（約 ${totalCount} 件）をごみ箱へ移動しますか？`,
      confirmLabel: 'フォルダーを空にする',
      isDanger: true,
      onCancel: () => setBatchModalConfig(null),
      onConfirm: async () => {
        const allUids = await fetchAllFolderUids(folder);
        if (!allUids) return;

        await executeBatchPipeline({
          targets: allUids,
          processingTitle: `「${folderDisplayName}」を空にしています`,
          completedTitle: 'フォルダーを空にしました',
          failureAction: 'ごみ箱へ移動',
          defaultDestinationName: 'ごみ箱',
          onAfterAll: () => reloadAfterBulk(folder),
          processChunk: async (chunk) => {
            unwrap(await batchApi.delete(folder, chunk), 'メールの削除に失敗しました');
            return { movedCount: chunk.length };
          },
        });
      },
    });
  }

  return {
    handleBatchDispatchAll,
    handleEmptyFolderAll,
  };
}
