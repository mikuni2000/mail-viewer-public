import React, { useState, useEffect, useRef, useCallback } from 'react';
import { FolderInfo, MailPageMeta, MailSummary, SearchCondition } from '../types/mail';
import { authFetch } from '../api/client';
import { detailCache } from '../api/detailCache';
import { queryClient } from '../api/queryClient';
import { MailListQueryKeyParams, MailListSnapshot, queryKeys } from '../api/queries';
import { buildMailStreamUrl, consumeMailStreamSse } from '../utils/mailStream';
import { getFetchErrorMessage, updateNetworkLogImapPool } from '../utils/networkActivity';
import { SortOrder } from './useMailSearch';

export interface UseMailListStreamOptions {
  currentFolder: string;
  activeQuery: string;
  activeSince: string;
  activeTarget: string;
  activeOffset: number;
  sortOrder: SortOrder;
  activeCondition: SearchCondition;
  setFolders: React.Dispatch<React.SetStateAction<FolderInfo[]>>;
  setCheckedUids: React.Dispatch<React.SetStateAction<Set<number>>>;
  setSortSupported: React.Dispatch<React.SetStateAction<boolean | null>>;
  loadFolders: () => Promise<void>;
  flushPendingSingleActionsRef: React.RefObject<() => Promise<unknown>>;
  replenishFromPrefetchRef: React.RefObject<
    (baseList: MailSummary[], targetSize?: number) => MailSummary[]
  >;
  listScrollRef: React.RefObject<HTMLDivElement | null>;
  savedListScrollTopRef: React.RefObject<number>;
}

export function useMailListStream({
  currentFolder,
  activeQuery,
  activeSince,
  activeTarget,
  activeOffset,
  sortOrder,
  activeCondition,
  setFolders,
  setCheckedUids,
  setSortSupported,
  loadFolders,
  flushPendingSingleActionsRef,
  replenishFromPrefetchRef,
  listScrollRef,
  savedListScrollTopRef,
}: UseMailListStreamOptions) {
  const [currentPage, setCurrentPage] = useState<number>(1);
  const [pageSize, setPageSize] = useState<number>(50);
  const [totalMessages, setTotalMessages] = useState<number>(0);
  const [totalPages, setTotalPages] = useState<number>(1);
  const [hasPrevious, setHasPrevious] = useState<boolean>(false);
  const [hasNext, setHasNext] = useState<boolean>(false);

  const [emails, setEmailsState] = useState<MailSummary[]>([]);
  const [emailsLoading, setEmailsLoading] = useState<boolean>(false);
  const [emailsStreaming, setEmailsStreaming] = useState<boolean>(false);
  const [emailsError, setEmailsError] = useState<string>('');

  const emailsRef = useRef<MailSummary[]>([]);
  const prefetchedEmailsRef = useRef<MailSummary[]>([]);
  const removedUidsRef = useRef<Set<number>>(new Set());
  const loadEmailsAbortRef = useRef<AbortController | null>(null);
  const loadEmailsSeqRef = useRef<number>(0);
  const activeListKeyRef = useRef<MailListQueryKeyParams | null>(null);
  const pageMetaRef = useRef<MailPageMeta | null>(null);

  useEffect(() => {
    emailsRef.current = emails;
  }, [emails]);

  const syncListCache = useCallback((nextEmails: MailSummary[], nextMeta: MailPageMeta | null) => {
    const key = activeListKeyRef.current;
    if (!key) return;
    queryClient.setQueryData<MailListSnapshot>(queryKeys.mailList(key), {
      emails: nextEmails,
      meta: nextMeta,
    });
  }, []);

  /**
   * `emails` state・`emailsRef`・TanStack Query キャッシュを常に同時に更新する setter。
   * 楽観更新（既読・スター・削除・移動・AI サマリ）後もキャッシュとの整合を保つ。
   */
  const setEmails: React.Dispatch<React.SetStateAction<MailSummary[]>> = useCallback(
    (updater) => {
      const next = typeof updater === 'function' ? updater(emailsRef.current) : updater;
      emailsRef.current = next;
      setEmailsState(next);
      syncListCache(next, pageMetaRef.current);
    },
    [syncListCache]
  );

  const resetListState = useCallback(() => {
    // 受信中の一覧が破棄後に書き戻されないよう中断する
    loadEmailsAbortRef.current?.abort();
    setEmailsLoading(false);
    setEmailsStreaming(false);
    setCurrentPage(1);
    setTotalMessages(0);
    setTotalPages(1);
    setHasPrevious(false);
    setHasNext(false);
    setEmailsState([]);
    emailsRef.current = [];
    activeListKeyRef.current = null;
    pageMetaRef.current = null;
    queryClient.removeQueries({ queryKey: queryKeys.mailListAll });
    prefetchedEmailsRef.current = [];
    removedUidsRef.current.clear();
  }, []);

  // メール一覧または検索結果のストリーミング逐次取得 (チャンク単位)
  async function loadEmails(
    folder: string = currentFolder,
    page: number = currentPage,
    refresh: boolean = false,
    query: string = activeQuery,
    since: string = activeSince,
    target: string = activeTarget,
    offset: number = activeOffset,
    sort: SortOrder = sortOrder,
    condition: SearchCondition | string = activeCondition,
    keepSelection: boolean = false
  ) {
    const requestSeq = ++loadEmailsSeqRef.current;
    if (loadEmailsAbortRef.current) {
      loadEmailsAbortRef.current.abort();
    }
    const abortController = new AbortController();
    loadEmailsAbortRef.current = abortController;
    const isStale = () => loadEmailsSeqRef.current !== requestSeq || abortController.signal.aborted;

    const resolvedSort = sort || sortOrder || 'arrival';
    activeListKeyRef.current = {
      folder,
      page,
      query: query ? query.trim() : '',
      since: since || '3m',
      target: target || 'header',
      offset,
      sort: resolvedSort,
      condition: condition || 'all',
    };

    setEmailsLoading(true);
    setEmailsStreaming(true);
    setEmailsError('');
    if (refresh) {
      detailCache.clear();
      queryClient.removeQueries({ queryKey: queryKeys.mailListAll });
      void loadFolders();
    }

    await flushPendingSingleActionsRef.current();
    if (isStale()) return;

    try {
      const url = buildMailStreamUrl({
        folder,
        page,
        refresh,
        query,
        since,
        target,
        offset,
        sort: resolvedSort,
        condition,
      });
      const res = await authFetch(url, { method: 'POST', signal: abortController.signal });
      if (isStale()) return;
      if (!res.ok) {
        if (res.status === 401) {
          // 401 ハンドラは authFetch 内で呼び出し済み
          setEmailsLoading(false);
          setEmailsStreaming(false);
          return;
        }
        const err = await res.json().catch(() => ({}));
        if (isStale()) return;
        setEmailsError(err.error || 'メール一覧の取得に失敗しました');
        setEmailsLoading(false);
        setEmailsStreaming(false);
        return;
      }

      if (!res.body) {
        throw new Error('ReadableStream not supported');
      }

      await consumeMailStreamSse(res.body, {
        onMeta: (meta) => {
          if (isStale()) return;
          pageMetaRef.current = meta;
          setCurrentPage(meta.page || page);
          setPageSize(meta.size || 50);
          setTotalMessages(meta.totalMessages || 0);
          setTotalPages(meta.totalPages || 1);
          setHasPrevious(meta.hasPrevious ?? false);
          setHasNext(meta.hasNext ?? false);
          if (!keepSelection) setCheckedUids(new Set());
          emailsRef.current = [];
          prefetchedEmailsRef.current = [];
          removedUidsRef.current.clear();
          setEmailsState([]);
          syncListCache([], meta);

          if (meta.sortSupported !== undefined && meta.sortSupported !== null) {
            setSortSupported(meta.sortSupported);
          }

          if (meta.folderTotalMessages !== undefined && meta.folderTotalMessages !== null) {
            setFolders((prev) =>
              prev.map((f) =>
                f.fullName === folder
                  ? {
                      ...f,
                      messageCount: meta.folderTotalMessages,
                      unreadCount:
                        meta.folderUnreadMessages !== undefined && meta.folderUnreadMessages !== null
                          ? meta.folderUnreadMessages
                          : f.unreadCount != null
                            ? Math.min(f.unreadCount, meta.folderTotalMessages)
                            : f.unreadCount,
                    }
                  : f
              )
            );
          }

          savedListScrollTopRef.current = 0;
          if (listScrollRef.current) {
            listScrollRef.current.scrollTop = 0;
          }
        },
        onChunk: (chunkEmails, isFirstChunk) => {
          if (isStale()) return;
          if (chunkEmails.length > 0) {
            const incoming = chunkEmails.filter((e) => !removedUidsRef.current.has(e.uid));
            if (incoming.length > 0) {
              const nextList = [...emailsRef.current, ...incoming];
              emailsRef.current = nextList;
              setEmailsState(nextList);
              syncListCache(nextList, pageMetaRef.current);
            }
          }
          if (isFirstChunk) {
            setEmailsLoading(false);
          }
        },
        onPrefetch: (prefetchEmails) => {
          if (isStale()) return;
          const incomingPrefetch = prefetchEmails.filter(
            (e) => !removedUidsRef.current.has(e.uid)
          );
          prefetchedEmailsRef.current = incomingPrefetch;
          if (
            removedUidsRef.current.size > 0 &&
            emailsRef.current.length < (pageSize || 50) &&
            prefetchedEmailsRef.current.length > 0
          ) {
            const replenished = replenishFromPrefetchRef.current(emailsRef.current, pageSize || 50);
            emailsRef.current = replenished;
            setEmailsState(replenished);
            syncListCache(replenished, pageMetaRef.current);
          }
        },
        onDone: (imapPool) => {
          if (imapPool) {
            updateNetworkLogImapPool(res, imapPool);
          }
          if (isStale()) return;
          syncListCache(emailsRef.current, pageMetaRef.current);
          setEmailsLoading(false);
          setEmailsStreaming(false);
        },
        onError: (errorMessage) => {
          if (isStale()) return;
          setEmailsError(errorMessage);
          setEmailsLoading(false);
          setEmailsStreaming(false);
        },
      });

      if (isStale()) return;
      setEmailsLoading(false);
      setEmailsStreaming(false);
    } catch (err: unknown) {
      if (isStale() || (err instanceof Error && err.name === 'AbortError')) {
        return;
      }
      setEmailsError(getFetchErrorMessage(err, 'メール一覧の通信に失敗しました'));
      setEmailsLoading(false);
      setEmailsStreaming(false);
    } finally {
      if (keepSelection && !isStale()) {
        // 一覧から消えたメールを、見えないまま操作の対象にしない
        const listed = new Set(emailsRef.current.map((mail) => mail.uid));
        setCheckedUids((prev) => new Set([...prev].filter((uid) => listed.has(uid))));
      }
    }
  }

  /** 選択を残したまま、今の一覧を読み直す */
  const reloadKeepingSelection = () =>
    loadEmails(
      currentFolder,
      currentPage,
      false,
      activeQuery,
      activeSince,
      activeTarget,
      activeOffset,
      sortOrder,
      activeCondition,
      true
    );

  const startItem = totalMessages > 0 ? (currentPage - 1) * pageSize + 1 : 0;
  const endItem = totalMessages > 0 ? Math.min(currentPage * pageSize, totalMessages) : 0;

  return {
    currentPage,
    setCurrentPage,
    pageSize,
    totalMessages,
    setTotalMessages,
    totalPages,
    hasPrevious,
    hasNext,
    startItem,
    endItem,
    emails,
    setEmails,
    emailsLoading,
    emailsStreaming,
    emailsError,
    emailsRef,
    prefetchedEmailsRef,
    removedUidsRef,
    loadEmails,
    reloadKeepingSelection,
    resetListState,
  };
}
