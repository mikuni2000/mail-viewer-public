import React from 'react';
import {
  FolderInfo,
  formatFolderDisplayName,
  isSentOrDraftsFolder,
  isTrashFolder,
} from '../types/mail';
import { batchApi, fetchFolderUids } from '../api/mailService';
import { useBatchPipeline } from './useBatchPipeline';

type BatchPipelineReturn = ReturnType<typeof useBatchPipeline>;

export interface UseFolderBulkActionsOptions {
  showToast: (message: string, type?: 'info' | 'success' | 'warning' | 'error') => void;
  folders: FolderInfo[];
  currentFolder: string;
  totalMessages: number;
  setBatchModalConfig: BatchPipelineReturn['setBatchModalConfig'];
  executeBatchPipeline: (
    opts: Parameters<BatchPipelineReturn['executeBatchPipeline']>[0]
  ) => Promise<void>;
  trackMovePromise: <T>(promise: Promise<T>) => Promise<T>;
  callbacksRef: React.MutableRefObject<{
    loadEmails: (folder?: string, page?: number, refresh?: boolean) => Promise<void>;
    loadFolders: () => Promise<void>;
    loadFolderCounts: (_isPolling?: boolean, forceNewMailCheck?: boolean) => Promise<void>;
  }>;
}

export function useFolderBulkActions({
  showToast,
  folders,
  currentFolder,
  totalMessages,
  setBatchModalConfig,
  executeBatchPipeline,
  trackMovePromise,
  callbacksRef,
}: UseFolderBulkActionsOptions) {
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

    setBatchModalConfig({
      isOpen: true,
      phase: 'confirm',
      title: 'フォルダー全件の振り分け',
      confirmMessage: `「${folderDisplayName}」内のすべてのメール（約 ${totalCount} 件）をルールに基づいて振り分けしますか？`,
      confirmLabel: '振り分け開始',
      onCancel: () => setBatchModalConfig(null),
      onConfirm: async () => {
        const allUids = await fetchAllFolderUids(folder);
        if (!allUids) return;

        await executeBatchPipeline({
          targets: allUids,
          processingTitle: `「${folderDisplayName}」全件振り分け中`,
          completedTitle: 'フォルダー全件の振り分け完了',
          onAfterAll: async () => {
            await callbacksRef.current.loadFolders();
            await callbacksRef.current.loadFolderCounts();
            callbacksRef.current.loadEmails(folder, 1);
          },
          processChunk: async (chunk) => {
            return await trackMovePromise(
              (async () => {
                const { data, response } = await batchApi.dispatch(folder, chunk);
                if (response.ok && data) {
                  return {
                    movedCount: data.movedCount,
                    skippedCount: data.skippedCount,
                    destinations: data.destinations ?? undefined,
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
          defaultDestinationName: 'ごみ箱',
          onAfterAll: async () => {
            await callbacksRef.current.loadFolders();
            await callbacksRef.current.loadFolderCounts();
            callbacksRef.current.loadEmails(folder, 1);
          },
          processChunk: async (chunk) => {
            const { response } = await batchApi.delete(folder, chunk);
            return {
              movedCount: response.ok ? chunk.length : 0,
              skippedCount: response.ok ? 0 : chunk.length,
            };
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
