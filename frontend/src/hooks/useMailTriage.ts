import React, { useRef, useState } from 'react';
import type { MailSummary } from '../types/mail';
import { DISPATCH_STAY_MESSAGE } from './useMailBatchActions';
import { PASSING_DETAIL_FETCH_DELAY_MS } from './useMailDetail';
import type { ToastType } from './useToast';

export type TriageAction = 'delete' | 'dispatch' | 'skip';

export interface UseMailTriageOptions {
  /** アカウントとフォルダーの組。待つ間に変わったら、続きの画面操作をやめる */
  contextKey: string;
  currentFolder: string;
  currentPage: number;
  pageSize: number;
  totalMessages: number;
  emailsLoading: boolean;
  emailsStreaming: boolean;
  emailsRef: React.RefObject<MailSummary[]>;
  selectedUidRef: React.RefObject<number | null>;
  selectEmail: (
    uid: number,
    folder?: string,
    replaceHistory?: boolean,
    detailFetchDelayMs?: number
  ) => void;
  backToList: () => void;
  loadEmails: (folder?: string, page?: number) => Promise<void>;
  handleDeleteEmails: (
    uids: number[],
    folder: string,
    options?: { closeAtEnd?: boolean; silentSuccess?: boolean }
  ) => Promise<void>;
  dispatchSingleEmail: (
    uid: number,
    folder: string,
    options?: { closeAtEnd?: boolean; silentSuccess?: boolean }
  ) => boolean;
  flushPendingSingleActions: () => Promise<string[] | null>;
  showToast: (message: string, type?: ToastType) => void;
}

/**
 * 表示中のメールを、確認なしで削除・振り分け・スキップして次のメールへ進めるフック。
 */
export function useMailTriage({
  contextKey,
  currentFolder,
  currentPage,
  pageSize,
  totalMessages,
  emailsLoading,
  emailsStreaming,
  emailsRef,
  selectedUidRef,
  selectEmail,
  backToList,
  loadEmails,
  handleDeleteEmails,
  dispatchSingleEmail,
  flushPendingSingleActions,
  showToast,
}: UseMailTriageOptions) {
  const [isFinishing, setIsFinishing] = useState<boolean>(false);
  const busyRef = useRef<boolean>(false);
  const onAdvanceRef = useRef<(() => void) | undefined>(undefined);
  const contextKeyRef = useRef(contextKey);
  contextKeyRef.current = contextKey;

  const triageDisabled = isFinishing || emailsLoading;

  const open = (uid: number) => {
    selectEmail(uid, currentFolder, true, PASSING_DETAIL_FETCH_DELAY_MS);
    onAdvanceRef.current?.();
  };

  /** 一覧からすぐに消し、次のメールを開く。通信は後でまとめて行う。動かないメールなら false を返す */
  function remove(action: TriageAction, uid: number): boolean {
    if (action === 'skip') return false;
    const options = { closeAtEnd: true, silentSuccess: true };
    if (action === 'delete') {
      void handleDeleteEmails([uid], currentFolder, options);
    } else if (!dispatchSingleEmail(uid, currentFolder, options)) {
      return false;
    }
    if (selectedUidRef.current !== null) onAdvanceRef.current?.();
    return true;
  }

  /**
   * サーバーに残っている続きを読み込み、まだ見ていない最初のメールを開く。
   * 一覧が減っている間は、続きが今のページに繰り上がっている。
   */
  async function openMore(knownUids: Set<number>) {
    const list = emailsRef.current;
    const selected = selectedUidRef.current;
    await loadEmails(currentFolder, list.length < pageSize ? currentPage : currentPage + 1);
    // 読み込みに失敗したときや、待つ間に別の画面へ移ったときは動かさない
    if (
      emailsRef.current === list ||
      contextKeyRef.current !== contextKey ||
      selectedUidRef.current !== selected
    ) {
      return;
    }
    const next = emailsRef.current.find((m) => !knownUids.has(m.uid));
    if (next) {
      open(next.uid);
    } else {
      backToList();
    }
  }

  /** 一覧の末尾のメールを処理する。続きがあれば開き、なければ一覧へ戻って知らせる */
  async function triageLast(action: TriageAction, uid: number) {
    const list = emailsRef.current;
    const knownUids = new Set(list.map((m) => m.uid));
    // 1 件減ると一覧と総数がともに 1 減るため、この判定は処理の前後で変わらない
    const hasMore = (currentPage - 1) * pageSize + list.length < totalMessages;

    const removed = remove(action, uid);
    // 先読み分から補充されたメールが、すでに開かれている
    if (removed && selectedUidRef.current !== null) return;

    if (hasMore) {
      await openMore(knownUids);
      return;
    }
    if (!removed) backToList();

    // 待機中の操作も送り切る。トーストは 1 つしか出ないため、結果と終わりを 1 文にまとめる
    const messages = await flushPendingSingleActions();
    // 失敗したときや、待つ間に別の画面へ移ったときは、それぞれの結果の知らせを残す
    if (messages === null || contextKeyRef.current !== contextKey) return;
    if (action === 'dispatch' && !removed) messages.push(DISPATCH_STAY_MESSAGE);
    showToast([...messages, '最後のメールまで確認しました'].join('。'), 'info');
  }

  /** onAdvance: 次のメールを開くのと同時に呼ぶ */
  async function triageEmail(action: TriageAction, uid: number, onAdvance?: () => void) {
    if (busyRef.current || triageDisabled) return;
    onAdvanceRef.current = onAdvance;
    const list = emailsRef.current;
    const index = list.findIndex((m) => m.uid === uid);
    if (index === -1) return;

    const next = list[index + 1];
    if (next) {
      if (!remove(action, uid)) open(next.uid);
      return;
    }
    // 一覧の受信中は、まだ続きがあるか分からない
    if (emailsStreaming) return;

    busyRef.current = true;
    setIsFinishing(true);
    try {
      await triageLast(action, uid);
    } finally {
      busyRef.current = false;
      setIsFinishing(false);
    }
  }

  return { triageEmail, triageDisabled };
}
