'use client';

import React, { useState, useEffect, useRef, useCallback } from 'react';
import {
  FolderInfo,
  NewMailNotice,
  QuotaInfo,
} from '../types/mail';
import { evaluateInitialNewMailFromRecent } from '../utils/mailApi';
import {
  getDesktopNotificationEnabled,
  isDesktopNotificationSupported,
  requestDesktopNotificationPermission,
  setDesktopNotificationEnabled as persistDesktopNotificationEnabled,
  showNewMailDesktopNotification,
} from '../utils/desktopNotification';

export interface UseNewMailPollingOptions {
  isMobile: boolean;
  isLoggedIn: boolean;
  currentFolder: string;
  folders: FolderInfo[];
  setFolders: React.Dispatch<React.SetStateAction<FolderInfo[]>>;
  setFoldersLoading: React.Dispatch<React.SetStateAction<boolean>>;
  foldersLoadingRef: React.MutableRefObject<boolean>;
  authFetch: (input: RequestInfo | URL, init?: RequestInit, label?: string) => Promise<Response>;
  showToast: (message: string, type?: 'info' | 'success' | 'warning' | 'error') => void;
  flushPendingMoveAndDispatch: () => Promise<void>;
  onFolderChange: (newFolder: string) => void;
  onLoadFolderFirstPage: (folder: string) => void;
}

/**
 * フォルダー通数・クォータ取得、定期ポーリング、新着通知（インライン/デスクトップ）、
 * およびフォルダー CRUD・EML アップロードを管理するフック。
 */
export function useNewMailPolling({
  isMobile,
  isLoggedIn,
  currentFolder,
  folders,
  setFolders,
  setFoldersLoading,
  foldersLoadingRef,
  authFetch,
  showToast,
  flushPendingMoveAndDispatch,
  onFolderChange,
  onLoadFolderFirstPage,
}: UseNewMailPollingOptions) {
  const [newMailNotice, setNewMailNotice] = useState<NewMailNotice | null>(null);
  const [newMailFolders, setNewMailFolders] = useState<string[]>([]);
  const [lastPolledAt, setLastPolledAt] = useState<Date | null>(null);
  const [quota, setQuota] = useState<QuotaInfo | null>(null);
  const [desktopNotificationEnabled, setDesktopNotificationEnabledState] = useState<boolean>(false);
  const desktopNotificationEnabledRef = useRef<boolean>(false);
  desktopNotificationEnabledRef.current = desktopNotificationEnabled;

  useEffect(() => {
    if (isMobile || !isDesktopNotificationSupported()) return;
    const saved = getDesktopNotificationEnabled();
    setDesktopNotificationEnabledState(saved && Notification.permission === 'granted');
  }, [isMobile]);

  const uidNextMapRef = useRef<Map<string, number>>(new Map());
  const inFlightMovePromisesRef = useRef<Set<Promise<void>>>(new Set());
  const isInitialFolderCountsLoadedRef = useRef<boolean>(false);
  const lastPollAtRef = useRef<number>(Date.now());
  const folderCountsLoadingRef = useRef<boolean>(false);
  const resetPollTimerRef = useRef<(() => void) | null>(null);

  const callbacksRef = useRef({
    flushPendingMoveAndDispatch,
    onFolderChange,
    onLoadFolderFirstPage,
  });
  callbacksRef.current = {
    flushPendingMoveAndDispatch,
    onFolderChange,
    onLoadFolderFirstPage,
  };

  const recordNewMailFoldersFromNotice = useCallback((notice: NewMailNotice | null) => {
    const folderNames =
      notice?.folders
        ?.filter((f) => !(notice.isInitial && f.isCurrent))
        .map((f) => f.fullName)
        .filter(Boolean) ?? [];
    if (folderNames.length === 0) return;
    setNewMailFolders((prev) => Array.from(new Set([...prev, ...folderNames])));
  }, []);

  const resetInitialNewMailTracking = useCallback(() => {
    isInitialFolderCountsLoadedRef.current = false;
    setNewMailFolders([]);
  }, []);

  const trackMovePromise = useCallback(<T,>(promise: Promise<T>): Promise<T> => {
    const voidPromise = promise.then(
      () => {},
      () => {}
    );
    inFlightMovePromisesRef.current.add(voidPromise);
    voidPromise.finally(() => {
      inFlightMovePromisesRef.current.delete(voidPromise);
    });
    return promise;
  }, []);

  async function loadFolderCounts(_isPolling: boolean = false, _forceNewMailCheck: boolean = false): Promise<void> {
    if (folderCountsLoadingRef.current) return;
    folderCountsLoadingRef.current = true;
    const statusLabel =
      _isPolling && !foldersLoadingRef.current
        ? '新着メールを確認中...'
        : 'フォルダーの通数を取得中...';
    try {
      // デバウンス中または通信中のMOVE/振り分け処理があれば先に完了を待ってCOPYUIDを確定させる
      await callbacksRef.current.flushPendingMoveAndDispatch();
      if (inFlightMovePromisesRef.current.size > 0) {
        await Promise.allSettled(Array.from(inFlightMovePromisesRef.current));
      }

      const res = await authFetch('/api/folders/counts', undefined, statusLabel);
      if (!res.ok) {
        return;
      }

      const countsData: unknown = await res.json();
      if (!Array.isArray(countsData)) {
        return;
      }

      const validCounts = countsData as FolderInfo[];
      lastPollAtRef.current = Date.now();
      setLastPolledAt(new Date());

      // 新着検知（サーバー側で Redis の uidNext 差分と自身の MOVE/振り分け分を差し引いて算出した recentCount > 0 で判定）
      const isInitialCheck = !isInitialFolderCountsLoadedRef.current;
      const notice = evaluateInitialNewMailFromRecent(
        validCounts,
        currentFolder,
        isInitialCheck
      );
      if (notice) {
        setNewMailNotice(notice);
        recordNewMailFoldersFromNotice(notice);
        if (!isMobile && desktopNotificationEnabledRef.current && document.visibilityState !== 'visible') {
          showNewMailDesktopNotification(notice);
        }
      }

      // 次回比較用に uidNextMap を更新 & 初回ロード完了フラグを設定
      for (const folder of validCounts) {
        if (folder.uidNext != null) {
          uidNextMapRef.current.set(folder.fullName, folder.uidNext);
        }
      }
      isInitialFolderCountsLoadedRef.current = true;

      setFolders((prev) => {
        if (prev.length === 0) return validCounts;
        const prevMap = new Map(prev.map((f) => [f.fullName, f]));
        return validCounts.map((c) => {
          const existing = prevMap.get(c.fullName);
          return existing ? { ...existing, ...c } : c;
        });
      });
    } catch (e) {
      console.warn('Failed to load folder counts', e);
    } finally {
      folderCountsLoadingRef.current = false;
    }
  }

  // 定期ポーリング（PC版: アクティブ時2分 / 非表示時5分、スマホ版: アクティブ時2分 / 非表示時は停止しタブ復帰時に60秒クールダウンでチェック）
  useEffect(() => {
    if (!isLoggedIn) return;

    const POLL_INTERVAL_ACTIVE = 120 * 1000;
    const POLL_INTERVAL_BACKGROUND = 300 * 1000;

    let timerId: NodeJS.Timeout | null = null;

    const clearPollTimer = () => {
      if (timerId) {
        clearTimeout(timerId);
        timerId = null;
      }
    };

    const schedulePoll = (ms: number) => {
      clearPollTimer();
      timerId = setTimeout(async () => {
        await loadFolderCounts(true);
        if (document.visibilityState === 'visible') {
          schedulePoll(POLL_INTERVAL_ACTIVE);
        } else if (!isMobile) {
          schedulePoll(POLL_INTERVAL_BACKGROUND);
        }
      }, ms);
    };

    resetPollTimerRef.current = () => {
      lastPollAtRef.current = Date.now();
      if (document.visibilityState === 'visible') {
        schedulePoll(POLL_INTERVAL_ACTIVE);
      } else if (!isMobile) {
        schedulePoll(POLL_INTERVAL_BACKGROUND);
      } else {
        clearPollTimer();
      }
    };

    const handleVisibilityChange = () => {
      if (document.visibilityState === 'visible') {
        if (Date.now() - lastPollAtRef.current >= 60 * 1000) {
          void loadFolderCounts(true);
        }
        schedulePoll(POLL_INTERVAL_ACTIVE);
      } else if (!isMobile) {
        schedulePoll(POLL_INTERVAL_BACKGROUND);
      } else {
        clearPollTimer();
      }
    };

    if (document.visibilityState === 'visible') {
      schedulePoll(POLL_INTERVAL_ACTIVE);
    } else if (!isMobile) {
      schedulePoll(POLL_INTERVAL_BACKGROUND);
    }
    document.addEventListener('visibilitychange', handleVisibilityChange);

    return () => {
      clearPollTimer();
      resetPollTimerRef.current = null;
      document.removeEventListener('visibilitychange', handleVisibilityChange);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isMobile, isLoggedIn, currentFolder]);

  const dismissNewMailNotice = () => {
    setNewMailNotice(null);
  };

  const toggleDesktopNotification = useCallback(async () => {
    if (desktopNotificationEnabledRef.current) {
      persistDesktopNotificationEnabled(false);
      setDesktopNotificationEnabledState(false);
      showToast('デスクトップ通知をオフにしました', 'info');
      return;
    }

    const permission = await requestDesktopNotificationPermission();
    if (permission === 'unsupported') {
      showToast('このブラウザはデスクトップ通知に対応していません', 'warning');
      return;
    }
    if (permission === 'denied') {
      persistDesktopNotificationEnabled(false);
      setDesktopNotificationEnabledState(false);
      showToast('ブラウザの通知がブロックされています。サイト設定から許可してください', 'warning');
      return;
    }

    persistDesktopNotificationEnabled(true);
    setDesktopNotificationEnabledState(true);
    showToast('デスクトップ通知を有効にしました（別タブ・他アプリ作業中に新着をお知らせします）', 'success');
  }, [showToast]);

  async function loadQuota() {
    try {
      const res = await authFetch('/api/quota');
      if (res.ok) {
        const data: QuotaInfo = await res.json();
        setQuota(data);
      }
    } catch {
      // 容量取得失敗時はサイレントに無視（非対応サーバー等）
    }
  }

  async function loadFolders() {
    foldersLoadingRef.current = true;
    setFoldersLoading(true);
    loadQuota();
    try {
      await loadFolderCounts(true);
    } catch (e) {
      console.warn('Failed to load folders', e);
    } finally {
      foldersLoadingRef.current = false;
      setFoldersLoading(false);
    }
  }

  async function handleCreateFolder(name: string): Promise<{ success: boolean; error?: string }> {
    const res = await authFetch('/api/folders', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name }),
    });
    const data = await res.json();
    if (res.ok && data.success) {
      await loadFolders();
      await loadFolderCounts();
      callbacksRef.current.onFolderChange(name);
      return { success: true };
    }
    return { success: false, error: data.error || 'フォルダーの作成に失敗しました' };
  }

  async function handleRenameFolder(newName: string): Promise<{ success: boolean; error?: string }> {
    const res = await authFetch('/api/folders/rename', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ oldName: currentFolder, newName }),
    });
    const data = await res.json();
    if (res.ok && data.success) {
      await loadFolders();
      await loadFolderCounts();
      callbacksRef.current.onFolderChange(newName);
      return { success: true };
    }
    return { success: false, error: data.error || 'フォルダー名の変更に失敗しました' };
  }

  async function handleDeleteFolder() {
    const currentInfo = folders.find((f) => f.fullName === currentFolder);
    const count = currentInfo?.messageCount ?? 0;
    if (count > 0) {
      alert(`フォルダー内にメールが存在するため削除できません（${count}件）。先にメールを移動または削除してください。`);
      return;
    }
    if (!window.confirm(`フォルダー「${currentFolder}」を削除しますか？`)) {
      return;
    }
    try {
      const res = await authFetch(`/api/folders?folder=${encodeURIComponent(currentFolder)}`, {
        method: 'DELETE',
      });
      const data = await res.json();
      if (res.ok && data.success) {
        callbacksRef.current.onFolderChange('INBOX');
        await loadFolders();
        await loadFolderCounts();
      } else {
        alert(data.error || 'フォルダーの削除に失敗しました');
      }
    } catch (err: any) {
      alert('通信エラーが発生しました: ' + (err.message || err));
    }
  }

  async function handleUploadEml(file: File, folder: string = currentFolder) {
    if (!file.name.toLowerCase().endsWith('.eml')) {
      showToast('.eml 形式のファイルを選択してください', 'warning');
      return;
    }
    const maxBytes = 25 * 1024 * 1024;
    if (file.size === 0) {
      showToast('空のファイルはアップロードできません', 'warning');
      return;
    }
    if (file.size > maxBytes) {
      showToast('ファイルサイズが上限（25MB）を超えています', 'warning');
      return;
    }

    showToast(`「${file.name}」をアップロード中...`, 'info');
    try {
      const formData = new FormData();
      formData.append('folder', folder);
      formData.append('file', file);
      const res = await authFetch('/api/folders/append-eml', {
        method: 'POST',
        body: formData,
      });
      const data = await res.json().catch(() => ({}));
      if (res.ok && data.success) {
        showToast(`「${file.name}」をフォルダーへ追加しました`, 'success');
        await loadFolderCounts();
        callbacksRef.current.onLoadFolderFirstPage(folder);
      } else {
        showToast(data.error || 'EMLファイルのアップロードに失敗しました', 'error');
      }
    } catch (err: any) {
      showToast('通信エラーが発生しました: ' + (err?.message || err), 'error');
    }
  }

  return {
    newMailNotice,
    setNewMailNotice,
    newMailFolders,
    setNewMailFolders,
    lastPolledAt,
    setLastPolledAt,
    quota,
    desktopNotificationEnabled,
    uidNextMapRef,
    inFlightMovePromisesRef,
    resetPollTimerRef,
    recordNewMailFoldersFromNotice,
    resetInitialNewMailTracking,
    trackMovePromise,
    loadFolderCounts,
    loadQuota,
    loadFolders,
    dismissNewMailNotice,
    toggleDesktopNotification,
    handleCreateFolder,
    handleRenameFolder,
    handleDeleteFolder,
    handleUploadEml,
  };
}
