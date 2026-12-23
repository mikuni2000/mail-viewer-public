'use client';

import React, { useState, useEffect, useRef, useCallback } from 'react';
import { FolderInfo, MailSummary, SearchCondition } from '../types/mail';
import { buildMailStreamUrl, consumeMailStreamSse } from '../utils/mailApi';
import { getFetchErrorMessage } from '../utils/networkActivity';
import { SortOrder } from './useMailSearch';

export interface UseMailListStreamOptions {
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>;
  handleAuthRequiredError: () => void;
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
  clearDetailFetchTimer: () => void;
  clearDetailCache: () => void;
  loadFolders: () => Promise<void>;
  flushPendingSingleActionsRef: React.MutableRefObject<() => Promise<void>>;
  replenishFromPrefetchRef: React.MutableRefObject<
    (baseList: MailSummary[], targetSize?: number) => MailSummary[]
  >;
  listScrollRef: React.RefObject<HTMLDivElement>;
  savedListScrollTopRef: React.MutableRefObject<number>;
}

export interface ResetListStateOptions {
  clearPageMeta?: boolean;
}

export function useMailListStream({
  authFetch,
  handleAuthRequiredError,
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
  clearDetailFetchTimer,
  clearDetailCache,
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

  const [emails, setEmails] = useState<MailSummary[]>([]);
  const [emailsLoading, setEmailsLoading] = useState<boolean>(false);
  const [emailsStreaming, setEmailsStreaming] = useState<boolean>(false);
  const [emailsError, setEmailsError] = useState<string>('');

  const emailsRef = useRef<MailSummary[]>([]);
  const prefetchedEmailsRef = useRef<MailSummary[]>([]);
  const removedUidsRef = useRef<Set<number>>(new Set());
  const loadEmailsAbortRef = useRef<AbortController | null>(null);
  const loadEmailsSeqRef = useRef<number>(0);

  useEffect(() => {
    emailsRef.current = emails;
  }, [emails]);

  const resetListState = useCallback((options?: ResetListStateOptions) => {
    setCurrentPage(1);
    setTotalMessages(0);
    setTotalPages(1);
    setHasPrevious(false);
    setHasNext(false);
    setEmails([]);
    emailsRef.current = [];
    if (!options?.clearPageMeta) {
      prefetchedEmailsRef.current = [];
      removedUidsRef.current.clear();
    }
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
    condition: SearchCondition | string = activeCondition
  ) {
    const requestSeq = ++loadEmailsSeqRef.current;
    if (loadEmailsAbortRef.current) {
      loadEmailsAbortRef.current.abort();
    }
    const abortController = new AbortController();
    loadEmailsAbortRef.current = abortController;
    const isStale = () => loadEmailsSeqRef.current !== requestSeq || abortController.signal.aborted;

    clearDetailFetchTimer();
    setEmailsLoading(true);
    setEmailsStreaming(true);
    setEmailsError('');
    if (refresh) {
      clearDetailCache();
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
        sort: sort || sortOrder || 'arrival',
        condition,
      });
      const res = await authFetch(url, { method: 'POST', signal: abortController.signal });
      if (isStale()) return;
      if (!res.ok) {
        if (res.status === 401) {
          handleAuthRequiredError();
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
          setCurrentPage(meta.page || page);
          setPageSize(meta.size || 50);
          setTotalMessages(meta.totalMessages || 0);
          setTotalPages(meta.totalPages || 1);
          setHasPrevious(meta.hasPrevious ?? false);
          setHasNext(meta.hasNext ?? false);
          setCheckedUids(new Set());
          emailsRef.current = [];
          prefetchedEmailsRef.current = [];
          removedUidsRef.current.clear();
          setEmails([]);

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
              setEmails(nextList);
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
            setEmails(replenished);
          }
        },
        onDone: () => {
          if (isStale()) return;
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
    }
  }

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
    resetListState,
  };
}
