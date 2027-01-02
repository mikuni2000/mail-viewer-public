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
import { queryClient } from '../api/queryClient';
import { mailDetailQuery } from '../api/queries';
import { detailCache } from '../api/detailCache';

// キーの押し続けやボタンの連打で通過しただけのメールを取得・既読化しないための待ち時間（ミリ秒）
export const PASSING_DETAIL_FETCH_DELAY_MS = 200;

export interface UseMailDetailOptions {
  singlePaneActive: boolean;
  currentFolder: string;
  folders: FolderInfo[];
  setFolders: React.Dispatch<React.SetStateAction<FolderInfo[]>>;
  emailsRef: React.RefObject<MailSummary[]>;
  setEmails: React.Dispatch<React.SetStateAction<MailSummary[]>>;
  prefetchedEmailsRef: React.RefObject<MailSummary[]>;
  setCheckedUids: React.Dispatch<React.SetStateAction<Set<number>>>;
  setContextMenuPos: React.Dispatch<React.SetStateAction<{ x: number; y: number } | null>>;
  inFlightMovePromisesRef: React.RefObject<Set<Promise<unknown>>>;
}

export function useMailDetail({
  singlePaneActive,
  currentFolder,
  folders,
  setFolders,
  emailsRef,
  setEmails,
  prefetchedEmailsRef,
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

  useEffect(() => {
    selectedUidRef.current = selectedUid;
  }, [selectedUid]);

  const clearDetailFetchTimer = useCallback(() => {
    if (detailFetchTimerRef.current) {
      clearTimeout(detailFetchTimerRef.current);
      detailFetchTimerRef.current = null;
    }
  }, []);

  const clearDetailCache = useCallback(() => {
    detailCache.clear();
  }, []);

  const updateCachedDetailAiSummary = useCallback((uid: number, summary: AiAnalysisSummary) => {
    detailCache.patch(uid, { aiAnalysisSummary: summary });
  }, []);

  /** 開いているメールを閉じる。待機中・通信中の本文取得が、閉じた後の表示に影響しないようにする */
  const clearSelectionState = useCallback(() => {
    clearDetailFetchTimer();
    activeUidRef.current = null;
    selectedUidRef.current = null;
    setSelectedUid(null);
    setDetail(null);
    setDetailLoading(false);
  }, [clearDetailFetchTimer]);

  async function loadMailDetail(uid: number, folder: string) {
    activeUidRef.current = uid;
    setDetailLoading(true);
    setDetailError('');
    setShowRawHeaders(false);
    const listedFlagged = () => emailsRef.current.find((e) => e.uid === uid)?.flagged;
    const flaggedAtStart = listedFlagged();

    try {
      const data = await queryClient.fetchQuery({ ...mailDetailQuery(folder, uid), staleTime: 0 });
      if (activeUidRef.current !== uid) return;
      const flaggedNow = listedFlagged();
      if (flaggedNow !== undefined && flaggedNow !== flaggedAtStart) {
        // 取得中にフラグを付け外ししたときは、応答に入っている古い状態で戻さない
        detailCache.patch(uid, { flagged: flaggedNow }, folder);
        setDetail({ ...data, flagged: flaggedNow });
        return;
      }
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
    detailFetchDelayMs: number = 0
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

    const cached = detailCache.get(folder, uid);
    if (cached) {
      markEmailSeenOptimistically(uid, folder);
      const seenDetail = cached.seen ? cached : { ...cached, seen: true };
      detailCache.patch(uid, { seen: true });
      setDetail(seenDetail);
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
        isPlaceholder: true,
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
        hasOneClickUnsubscribe: summary.hasOneClickUnsubscribe,
      });
    } else {
      setDetail(null);
    }

    if (detailFetchDelayMs > 0) {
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
      }, detailFetchDelayMs);
    } else {
      markEmailSeenOptimistically(uid, folder);
      void loadMailDetail(uid, folder);
    }
  }

  function backToList() {
    clearSelectionState();
    setViewMode('list');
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
    clearDetailCache,
    updateCachedDetailAiSummary,
    clearSelectionState,
    selectEmail,
    backToList,
  };
}
