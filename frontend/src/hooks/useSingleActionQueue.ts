'use client';

import { useRef, useCallback } from 'react';

interface PendingDelete {
  folder: string;
  uids: number[];
  isTrash: boolean;
  timer: ReturnType<typeof setTimeout> | null;
}

interface PendingMove {
  sourceFolder: string;
  targetFolder: string;
  destDisplayName: string;
  uids: number[];
  timer: ReturnType<typeof setTimeout> | null;
}

interface PendingDispatch {
  sourceFolder: string;
  uids: number[];
  unreadUids: number[];
  timer: ReturnType<typeof setTimeout> | null;
}

export interface UseSingleActionQueueOptions {
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>;
  currentPage: number;
  showToast: (message: string, type?: any) => void;
  trackMovePromise: <T>(p: Promise<T>) => Promise<T>;
  onDispatchSuccess?: (sourceFolder: string, data: any, unreadUids: number[]) => void;
  /** 失敗時に一覧とフォルダー件数を再取得するコールバック */
  onFlushError: (folder: string, page: number) => void;
}

/**
 * 単一メールの削除・移動をデバウンスしてまとめて送信するキュー管理フック。
 */
export function useSingleActionQueue({
  authFetch,
  currentPage,
  showToast,
  trackMovePromise,
  onDispatchSuccess,
  onFlushError,
}: UseSingleActionQueueOptions) {
  const pendingDeleteRef = useRef<PendingDelete | null>(null);
  const pendingMoveRef = useRef<PendingMove | null>(null);
  const pendingDispatchRef = useRef<PendingDispatch | null>(null);

  const flushPendingDeletes = useCallback(async () => {
    const pending = pendingDeleteRef.current;
    if (!pending || pending.uids.length === 0) return;
    if (pending.timer) {
      clearTimeout(pending.timer);
    }
    pendingDeleteRef.current = null;

    const { folder, uids, isTrash } = pending;
    try {
      const res = await authFetch('/api/messages/batch-delete', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ folder, uids }),
      });
      if (!res.ok) throw new Error('メールの削除に失敗しました');
      showToast(
        isTrash
          ? `${uids.length}通のメールを完全に削除しました`
          : `${uids.length}通のメールをごみ箱へ移動しました`,
        'success'
      );
    } catch (err: any) {
      showToast(err.message || 'メールの削除に失敗しました', 'error');
      onFlushError(folder, currentPage);
    }
  }, [authFetch, currentPage, showToast]); // eslint-disable-line react-hooks/exhaustive-deps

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
          const res = await authFetch('/api/messages/batch-move', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ folder: sourceFolder, targetFolder, uids }),
          });
          if (!res.ok) throw new Error('メールの移動に失敗しました');
        })()
      );
      showToast(`${uids.length}通のメールを「${destDisplayName}」へ移動しました`, 'success');
    } catch (err: any) {
      showToast(err.message || 'メールの移動に失敗しました', 'error');
      onFlushError(sourceFolder, currentPage);
    }
  }, [authFetch, currentPage, showToast, trackMovePromise]); // eslint-disable-line react-hooks/exhaustive-deps

  const flushPendingDispatches = useCallback(async () => {
    const pending = pendingDispatchRef.current;
    if (!pending || pending.uids.length === 0) return;
    if (pending.timer) {
      clearTimeout(pending.timer);
    }
    pendingDispatchRef.current = null;

    const { sourceFolder, uids, unreadUids } = pending;
    try {
      const data = await trackMovePromise(
        (async () => {
          const res = await authFetch('/api/messages/batch-dispatch', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ folder: sourceFolder, uids }),
          });
          if (!res.ok) throw new Error('振り分け処理に失敗しました');
          return await res.json();
        })()
      );
      if (onDispatchSuccess) {
        onDispatchSuccess(sourceFolder, data, unreadUids);
      }
    } catch (err: any) {
      showToast(err.message || 'メールの振り分けに失敗しました', 'error');
      onFlushError(sourceFolder, currentPage);
    }
  }, [authFetch, currentPage, onDispatchSuccess, showToast, trackMovePromise]); // eslint-disable-line react-hooks/exhaustive-deps

  const flushPendingSingleActions = useCallback(async () => {
    await Promise.all([flushPendingDeletes(), flushPendingMoves(), flushPendingDispatches()]);
  }, [flushPendingDeletes, flushPendingMoves, flushPendingDispatches]);

  return {
    pendingDeleteRef,
    pendingMoveRef,
    pendingDispatchRef,
    flushPendingDeletes,
    flushPendingMoves,
    flushPendingDispatches,
    flushPendingSingleActions,
  };
}
