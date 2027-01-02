import { useRef, useCallback } from 'react';
import type { ToastType } from './useToast';

const SINGLE_ACTION_DEBOUNCE_MS = 600;

export interface SingleAction {
  /** 同じキーの操作を 1 回の通信にまとめる */
  key: string;
  folder: string;
  /** まとめたメールを送り、知らせる内容を返す */
  send: (
    uids: number[],
    unreadUids: ReadonlySet<number>
  ) => Promise<{ message: string; type: ToastType }>;
}

interface PendingAction extends SingleAction {
  uids: Set<number>;
  unreadUids: Set<number>;
  silentSuccess: boolean;
  timer?: ReturnType<typeof setTimeout>;
}

export interface UseSingleActionQueueOptions {
  showToast: (message: string, type?: ToastType) => void;
  trackMovePromise: <T>(p: Promise<T>) => Promise<T>;
  /** 待ち時間が過ぎて送り終えたあと、減った一覧を補充するコールバック */
  onSent: (folder: string) => void;
  /** 失敗時に一覧とフォルダー件数を再取得するコールバック */
  onError: (folder: string) => void;
}

/**
 * 単一メールの削除・移動・振り分けをデバウンスしてまとめて送信するキュー管理フック。
 */
export function useSingleActionQueue(options: UseSingleActionQueueOptions) {
  const pendingRef = useRef(new Map<string, PendingAction>());
  const optionsRef = useRef(options);
  optionsRef.current = options;

  /** 待機中の操作を送り、知らせた文を返す（失敗したら null） */
  const flush = useCallback(async (pending: PendingAction): Promise<string | null> => {
    clearTimeout(pending.timer);
    pendingRef.current.delete(pending.key);
    const { folder, send, uids, unreadUids, silentSuccess } = pending;
    try {
      const { message, type } = await optionsRef.current.trackMovePromise(
        send([...uids], unreadUids)
      );
      if (!(silentSuccess && type === 'success')) {
        optionsRef.current.showToast(message, type);
      }
      return message;
    } catch (err: unknown) {
      optionsRef.current.showToast(err instanceof Error ? err.message : '処理に失敗しました', 'error');
      optionsRef.current.onError(folder);
      return null;
    }
  }, []);

  const enqueueSingleAction = useCallback(
    (action: SingleAction, uid: number, isUnread: boolean, silentSuccess: boolean = false) => {
      const existing = pendingRef.current.get(action.key);
      const pending: PendingAction = existing ?? {
        ...action,
        uids: new Set(),
        unreadUids: new Set(),
        silentSuccess,
      };
      // 同じキーに通知が必要な操作（一覧・詳細メニュー等）が混ざったときは成功トーストを出す
      if (existing && !silentSuccess) {
        pending.silentSuccess = false;
      }
      pendingRef.current.set(action.key, pending);
      pending.uids.add(uid);
      if (isUnread) pending.unreadUids.add(uid);
      clearTimeout(pending.timer);
      pending.timer = setTimeout(async () => {
        if ((await flush(pending)) !== null) optionsRef.current.onSent(action.folder);
      }, SINGLE_ACTION_DEBOUNCE_MS);
    },
    [flush]
  );

  /** 待機中の操作をすべて送り、知らせた文を返す（1 つでも失敗したら null） */
  const flushPendingSingleActions = useCallback(async (): Promise<string[] | null> => {
    const messages = await Promise.all([...pendingRef.current.values()].map(flush));
    return messages.every((message) => message !== null) ? messages : null;
  }, [flush]);

  return { enqueueSingleAction, flushPendingSingleActions };
}
