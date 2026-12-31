import { useCallback, useEffect, useRef, useState } from 'react';
import type { SortRuleSender } from '../types/mail';
import { countSortRuleSenders, fetchFolderUids } from '../api/mailService';

const SENDER_CHUNK_SIZE = 100;
/** 使い回せる IMAP 接続の数（imap.pool.max-idle-per-user の既定値）に合わせる */
const PARALLEL_REQUESTS = 2;

export interface SortRuleSendersState {
  loading: boolean;
  processed: number;
  /** UID 一覧を取得するまでは null */
  total: number | null;
  senders: SortRuleSender[];
  /** 差出人のアドレスを読み取れなかったメールの件数 */
  unknownCount: number;
  error: string;
}

const INITIAL: SortRuleSendersState = {
  loading: false,
  processed: 0,
  total: null,
  senders: [],
  unknownCount: 0,
  error: '',
};

/** フォルダー内のメールの差出人を、分けて問い合わせて数える。止めたときは、そこまでの結果を残す。 */
export function useSortRuleSenders(isOpen: boolean, folder?: string) {
  const [state, setState] = useState<SortRuleSendersState>(INITIAL);
  const abortRef = useRef<AbortController | null>(null);

  const load = useCallback(async () => {
    abortRef.current?.abort();
    if (!folder) {
      setState(INITIAL);
      return;
    }
    const controller = new AbortController();
    abortRef.current = controller;
    const { signal } = controller;
    const byAddress = new Map<string, SortRuleSender>();
    let unknownCount = 0;

    setState({ ...INITIAL, loading: true });
    try {
      const uids = await fetchFolderUids(folder, signal);
      if (signal.aborted) return;
      setState((prev) => ({ ...prev, total: uids.length }));
      let next = 0;
      const work = async () => {
        while (next < uids.length && !signal.aborted) {
          const chunk = uids.slice(next, (next += SENDER_CHUNK_SIZE));
          const res = await countSortRuleSenders(folder, chunk, signal);
          if (signal.aborted) return;
          unknownCount += res.unknownCount;
          for (const sender of res.senders) {
            const count = (byAddress.get(sender.address)?.count ?? 0) + sender.count;
            byAddress.set(sender.address, { ...sender, count });
          }
          const senders = [...byAddress.values()];
          setState((prev) => ({ ...prev, processed: prev.processed + chunk.length, senders, unknownCount }));
        }
      };
      await Promise.all(Array.from({ length: PARALLEL_REQUESTS }, work));
      if (!signal.aborted) setState((prev) => ({ ...prev, loading: false }));
    } catch (err) {
      if (signal.aborted) return;
      controller.abort();
      const error = err instanceof Error ? err.message : '差出人の取得に失敗しました';
      setState((prev) => ({ ...prev, loading: false, error }));
    }
  }, [folder]);

  const stop = useCallback(() => {
    abortRef.current?.abort();
    setState((prev) => ({ ...prev, loading: false }));
  }, []);

  useEffect(() => {
    if (!isOpen) return;
    void load();
    return () => abortRef.current?.abort();
  }, [isOpen, load]);

  return { ...state, reload: load, stop };
}
