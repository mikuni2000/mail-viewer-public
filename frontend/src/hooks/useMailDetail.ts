'use client';

import React, { useState, useEffect, useRef, useCallback } from 'react';
import {
  FolderInfo,
  MailSummary,
  MailDetail,
  AiAnalysisSummary,
  isSpamFolder,
  buildOptimisticAuthResult,
  getFolderQueryString,
} from '../types/mail';
import { getFetchErrorMessage } from '../utils/networkActivity';

// 削除・移動後に自動選択された次メールの本文取得ディレイ時間（ミリ秒）
// デバウンス時間より長くすることで、連打中に中間メールのIMAP詳細取得が割り込むのを防ぐ
const AUTO_DETAIL_FETCH_DELAY_MS = 900;
const MAX_DETAIL_CACHE_SIZE = 50;

export interface UseMailDetailOptions {
  singlePaneActive: boolean;
  currentFolder: string;
  folders: FolderInfo[];
  setFolders: React.Dispatch<React.SetStateAction<FolderInfo[]>>;
  emailsRef: React.MutableRefObject<MailSummary[]>;
  setEmails: React.Dispatch<React.SetStateAction<MailSummary[]>>;
  prefetchedEmailsRef: React.MutableRefObject<MailSummary[]>;
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>;
  setCheckedUids: React.Dispatch<React.SetStateAction<Set<number>>>;
  setContextMenuPos: React.Dispatch<React.SetStateAction<{ x: number; y: number } | null>>;
  inFlightMovePromisesRef: React.MutableRefObject<Set<Promise<unknown>>>;
}

export function useMailDetail({
  singlePaneActive,
  currentFolder,
  folders,
  setFolders,
  emailsRef,
  setEmails,
  prefetchedEmailsRef,
  authFetch,
  setCheckedUids,
  setContextMenuPos,
  inFlightMovePromisesRef,
}: UseMailDetailOptions) {
  // 1画面切替モード時のビュー状態: 'list' (一覧画面) または 'detail' (詳細画面)
  const [viewMode, setViewMode] = useState<'list' | 'detail'>('list');

  // メール詳細 & 選択状態 (UIDベース)
  const [selectedUid, setSelectedUid] = useState<number | null>(null);
  const [detail, setDetail] = useState<MailDetail | null>(null);
  const [detailLoading, setDetailLoading] = useState<boolean>(false);
  const [detailError, setDetailError] = useState<string>('');
  const [showRawHeaders, setShowRawHeaders] = useState<boolean>(false);
  const [bodyFormat, setBodyFormat] = useState<'html' | 'text'>('html');

  const detailScrollRef = useRef<HTMLDivElement>(null);
  const activeUidRef = useRef<number | null>(null);
  const selectedUidRef = useRef<number | null>(null);
  const detailFetchTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const mailDetailCacheRef = useRef<Map<number, MailDetail>>(new Map());

  useEffect(() => {
    selectedUidRef.current = selectedUid;
  }, [selectedUid]);

  const cacheMailDetail = useCallback((uid: number, data: MailDetail) => {
    const cache = mailDetailCacheRef.current;
    if (cache.has(uid)) {
      cache.delete(uid);
    } else if (cache.size >= MAX_DETAIL_CACHE_SIZE) {
      const oldestKey = cache.keys().next().value;
      if (oldestKey !== undefined) {
        cache.delete(oldestKey);
      }
    }
    cache.set(uid, data);
  }, []);

  const clearDetailFetchTimer = useCallback(() => {
    if (detailFetchTimerRef.current) {
      clearTimeout(detailFetchTimerRef.current);
      detailFetchTimerRef.current = null;
    }
  }, []);

  const clearDetailCache = useCallback(() => {
    mailDetailCacheRef.current.clear();
  }, []);

  const updateCachedDetailAiSummary = useCallback((uid: number, summary: AiAnalysisSummary) => {
    const cachedDetail = mailDetailCacheRef.current.get(uid);
    if (cachedDetail) {
      mailDetailCacheRef.current.set(uid, { ...cachedDetail, aiAnalysisSummary: summary });
    }
  }, []);

  const clearSelectionState = useCallback(() => {
    setSelectedUid(null);
    setDetail(null);
  }, []);

  async function loadMailDetail(uid: number, folder: string) {
    activeUidRef.current = uid;
    setDetailLoading(true);
    setDetailError('');
    setShowRawHeaders(false);

    try {
      const res = await authFetch(`/api/messages/${uid}?folder=${encodeURIComponent(folder)}`);
      if (activeUidRef.current !== uid) return;
      if (!res.ok) {
        const err = await res.json();
        setDetailError(err.error || 'メール詳細の取得に失敗しました');
        return;
      }
      const data: MailDetail = await res.json();
      if (activeUidRef.current !== uid) return;
      data.seen = true;
      cacheMailDetail(uid, data);
      setDetail(data);
    } catch (err) {
      if (activeUidRef.current === uid) {
        setDetailError(getFetchErrorMessage(err, '詳細の通信に失敗しました'));
      }
    } finally {
      if (activeUidRef.current === uid) {
        setDetailLoading(false);
      }
    }
  }

  function markEmailSeenOptimistically(uid: number, folder: string) {
    const target = emailsRef.current.find((e) => e.uid === uid);
    if (target && !target.seen) {
      setFolders((fPrev) =>
        fPrev.map((f) =>
          f.fullName === folder && f.unreadCount != null && f.unreadCount > 0
            ? { ...f, unreadCount: f.unreadCount - 1 }
            : f
        )
      );
      const nextList = emailsRef.current.map((e) =>
        e.uid === uid ? { ...e, seen: true } : e
      );
      emailsRef.current = nextList;
      setEmails(nextList);
    }
  }

  function selectEmail(
    uid: number,
    folder: string = currentFolder,
    replaceHistory: boolean = false,
    deferDetailFetch: boolean = false
  ) {
    clearDetailFetchTimer();
    setContextMenuPos(null);
    setCheckedUids(singlePaneActive ? new Set() : new Set([uid]));

    selectedUidRef.current = uid;
    activeUidRef.current = uid;
    setSelectedUid(uid);
    setBodyFormat('html');
    setShowRawHeaders(false);
    setViewMode('detail');
    if (singlePaneActive) {
      const pathname = typeof window !== 'undefined' ? window.location.pathname : '';
      const stateObj = { view: 'detail', uid };
      const urlStr = `${pathname}${getFolderQueryString(folder)}`;
      if (replaceHistory) {
        window.history.replaceState(stateObj, '', urlStr);
      } else {
        window.history.pushState(stateObj, '', urlStr);
      }
    }
    if (detailScrollRef.current) {
      detailScrollRef.current.scrollTop = 0;
    }

    const cached = mailDetailCacheRef.current.get(uid);
    if (cached) {
      cacheMailDetail(uid, cached);
      markEmailSeenOptimistically(uid, folder);
      cached.seen = true;
      setDetail(cached);
      setDetailLoading(false);
      return;
    }

    const folderInfo = folders.find((f) => f.fullName === folder);
    const folderRole = folderInfo?.role;
    const summary =
      emailsRef.current.find((e) => e.uid === uid) ||
      prefetchedEmailsRef.current.find((e) => e.uid === uid);
    if (summary) {
      setDetail({
        uid: summary.uid,
        folder,
        subject: summary.subject,
        from: summary.fromHeader?.raw || summary.from,
        to: summary.to || '',
        cc: summary.cc || null,
        bcc: summary.bcc || null,
        replyTo: summary.replyTo || null,
        sentDate: summary.sentDate,
        internalDate: summary.internalDate || null,
        receivedDate: summary.receivedDate || null,
        textBody: '',
        htmlBody: '',
        attachments: [],
        seen: true,
        flagged: summary.flagged || false,
        bimiLogoUrl: summary.bimiLogoUrl,
        authResult:
          summary.authResult ||
          buildOptimisticAuthResult(summary.authStatus, summary.dmarcDomain),
        rawAllHeaders: null,
        fromHeader: summary.fromHeader || null,
        isSpam: folderRole === 'JUNK' || isSpamFolder(folder, folderRole),
        role: folderRole,
      });
    } else {
      setDetail(null);
    }

    if (deferDetailFetch) {
      setDetailLoading(true);
      detailFetchTimerRef.current = setTimeout(async () => {
        detailFetchTimerRef.current = null;
        if (inFlightMovePromisesRef.current.size > 0) {
          await Promise.allSettled(Array.from(inFlightMovePromisesRef.current));
        }
        if (selectedUidRef.current === uid) {
          markEmailSeenOptimistically(uid, folder);
          void loadMailDetail(uid, folder);
        }
      }, AUTO_DETAIL_FETCH_DELAY_MS);
    } else {
      markEmailSeenOptimistically(uid, folder);
      void loadMailDetail(uid, folder);
    }
  }

  function backToList() {
    clearDetailFetchTimer();
    setViewMode('list');
    selectedUidRef.current = null;
    setSelectedUid(null);
    setDetail(null);
    setCheckedUids(new Set());
  }

  // 本文形式の判定（HTMLとプレーンテキストのマルチパート判定）
  const hasHtml = Boolean(detail?.htmlBody && detail.htmlBody.trim() !== '');
  const hasText = Boolean(detail?.textBody && detail.textBody.trim() !== '');
  const hasBothParts = hasHtml && hasText;
  const currentFormat: 'html' | 'text' = hasBothParts ? bodyFormat : hasHtml ? 'html' : 'text';

  return {
    viewMode,
    setViewMode,
    selectedUid,
    setSelectedUid,
    detail,
    setDetail,
    detailLoading,
    detailError,
    showRawHeaders,
    setShowRawHeaders,
    bodyFormat,
    setBodyFormat,
    hasBothParts,
    currentFormat,
    detailScrollRef,
    selectedUidRef,
    mailDetailCacheRef,
    clearDetailFetchTimer,
    clearDetailCache,
    updateCachedDetailAiSummary,
    clearSelectionState,
    selectEmail,
    backToList,
  };
}
