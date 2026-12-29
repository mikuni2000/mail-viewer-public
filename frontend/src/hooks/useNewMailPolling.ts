import React, { useState, useEffect, useRef, useCallback } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { FolderInfo, NewMailNotice } from '../types/mail';
import { folderApi } from '../api/mailService';
import { apiErrorMessage } from '../api/client';
import { folderCountsQuery, quotaQuery, queryKeys } from '../api/queries';
import { evaluateInitialNewMailFromRecent } from '../utils/newMailNotice';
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
  activeAccountId: string;
  currentFolder: string;
  folders: FolderInfo[];
  setFolders: React.Dispatch<React.SetStateAction<FolderInfo[]>>;
  setFoldersLoading: React.Dispatch<React.SetStateAction<boolean>>;
  foldersLoadingRef: React.RefObject<boolean>;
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
  activeAccountId,
  currentFolder,
  folders,
  setFolders,
  setFoldersLoading,
  foldersLoadingRef,
  showToast,
  flushPendingMoveAndDispatch,
  onFolderChange,
  onLoadFolderFirstPage,
}: UseNewMailPollingOptions) {
  const [newMailNotice, setNewMailNotice] = useState<NewMailNotice | null>(null);
  const [newMailFolders, setNewMailFolders] = useState<string[]>([]);
  const [lastPolledAt, setLastPolledAt] = useState<Date | null>(null);
  const queryClient = useQueryClient();
  // 容量情報は取得失敗（非対応サーバー等）時はサイレントに無視し、null として扱う
  const { data: quotaData } = useQuery({
    ...quotaQuery(activeAccountId),
    enabled: isLoggedIn,
  });
  const quota = quotaData ?? null;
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

  async function loadFolderCounts(
    isPolling: boolean = false,
    isBackground: boolean = false
  ): Promise<void> {
    if (folderCountsLoadingRef.current) return;
    folderCountsLoadingRef.current = true;
    const sendBackground = isBackground && !foldersLoadingRef.current;
    const statusLabel = sendBackground
      ? '新着メールを自動確認中...'
      : isPolling && !foldersLoadingRef.current
        ? '新着メールを確認中...'
        : 'フォルダーの通数を取得中...';
    try {
      // デバウンス中または通信中のMOVE/振り分け処理があれば先に完了を待ってCOPYUIDを確定させる
      await callbacksRef.current.flushPendingMoveAndDispatch();
      if (inFlightMovePromisesRef.current.size > 0) {
        await Promise.allSettled(Array.from(inFlightMovePromisesRef.current));
      }

      const validCounts = await queryClient.fetchQuery(folderCountsQuery(statusLabel, sendBackground));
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
        await loadFolderCounts(true, true);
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

  function loadQuota() {
    return queryClient.invalidateQueries({ queryKey: queryKeys.quotaAll });
  }

  async function loadFolders() {
    foldersLoadingRef.current = true;
    setFoldersLoading(true);
    void loadQuota();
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
    const { data, error, response } = await folderApi.create(name);
    if (response.ok && data?.success) {
      await loadFolders();
      await loadFolderCounts();
      callbacksRef.current.onFolderChange(name);
      return { success: true };
    }
    return { success: false, error: apiErrorMessage(error ?? data, 'フォルダーの作成に失敗しました') };
  }

  async function handleRenameFolder(newName: string): Promise<{ success: boolean; error?: string }> {
    const { data, error, response } = await folderApi.rename(currentFolder, newName);
    if (response.ok && data?.success) {
      await loadFolders();
      await loadFolderCounts();
      callbacksRef.current.onFolderChange(newName);
      return { success: true };
    }
    return { success: false, error: apiErrorMessage(error ?? data, 'フォルダー名の変更に失敗しました') };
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
      const { data, error, response } = await folderApi.remove(currentFolder);
      if (response.ok && data?.success) {
        callbacksRef.current.onFolderChange('INBOX');
        await loadFolders();
        await loadFolderCounts();
      } else {
        alert(apiErrorMessage(error ?? data, 'フォルダーの削除に失敗しました'));
      }
    } catch (err: unknown) {
      alert('通信エラーが発生しました: ' + (err instanceof Error ? err.message : err));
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
      const { data, error, response } = await folderApi.appendEml(folder, file);
      if (response.ok && data?.success) {
        showToast(`「${file.name}」をフォルダーへ追加しました`, 'success');
        await loadFolderCounts();
        callbacksRef.current.onLoadFolderFirstPage(folder);
      } else {
        showToast(apiErrorMessage(error ?? data, 'EMLファイルのアップロードに失敗しました'), 'error');
      }
    } catch (err: unknown) {
      showToast('通信エラーが発生しました: ' + (err instanceof Error ? err.message : err), 'error');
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
