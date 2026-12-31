import { useRef, useCallback } from 'react';
import { batchApi } from '../api/mailService';
import type { ToastType } from './useToast';

interface PendingDelete {
  folder: string;
  uids: number[];
  timer: ReturnType<typeof setTimeout> | null;
}

interface PendingMove {
  sourceFolder: string;
  targetFolder: string;
  destDisplayName: string;
  uids: number[];
  timer: ReturnType<typeof setTimeout> | null;
}

export interface UseSingleActionQueueOptions {
  currentPage: number;
  showToast: (message: string, type?: ToastType) => void;
  trackMovePromise: <T>(p: Promise<T>) => Promise<T>;
  /** 失敗時に一覧とフォルダー件数を再取得するコールバック */
  onFlushError: (folder: string, page: number) => void;
}

/**
 * 単一メールの削除・移動をデバウンスしてまとめて送信するキュー管理フック。
 */
export function useSingleActionQueue({
  currentPage,
  showToast,
  trackMovePromise,
  onFlushError,
}: UseSingleActionQueueOptions) {
  const pendingDeleteRef = useRef<PendingDelete | null>(null);
  const pendingMoveRef = useRef<PendingMove | null>(null);
  const onFlushErrorRef = useRef(onFlushError);
  onFlushErrorRef.current = onFlushError;

  const flushPendingDeletes = useCallback(async () => {
    const pending = pendingDeleteRef.current;
    if (!pending || pending.uids.length === 0) return;
    if (pending.timer) {
      clearTimeout(pending.timer);
    }
    pendingDeleteRef.current = null;

    const { folder, uids } = pending;
    try {
      const { response } = await batchApi.delete(folder, uids);
      if (!response.ok) throw new Error('メールの削除に失敗しました');
      showToast(`${uids.length}通のメールをごみ箱へ移動しました`, 'success');
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : 'メールの削除に失敗しました', 'error');
      onFlushErrorRef.current(folder, currentPage);
    }
  }, [currentPage, showToast]);

  const flushPendingMoves = useCallback(async () => {
    const pending = pendingMoveRef.current;
    if (!pending || pending.uids.length === 0) return;
    if (pending.timer) {
      clearTimeout(pending.timer);
    }
    pendingMoveRef.current = null;

    const { sourceFolder, targetFolder, destDisplayName, uids } = pending;
    try {
      await trackMovePromise(
        (async () => {
          const { response } = await batchApi.move(sourceFolder, targetFolder, uids);
          if (!response.ok) throw new Error('メールの移動に失敗しました');
        })()
      );
      showToast(`${uids.length}通のメールを「${destDisplayName}」へ移動しました`, 'success');
    } catch (err: unknown) {
      showToast(err instanceof Error ? err.message : 'メールの移動に失敗しました', 'error');
      onFlushErrorRef.current(sourceFolder, currentPage);
    }
  }, [currentPage, showToast, trackMovePromise]);

  const flushPendingSingleActions = useCallback(async () => {
    await Promise.all([flushPendingDeletes(), flushPendingMoves()]);
  }, [flushPendingDeletes, flushPendingMoves]);

  return {
    pendingDeleteRef,
    pendingMoveRef,
    flushPendingDeletes,
    flushPendingMoves,
    flushPendingSingleActions,
  };
}
