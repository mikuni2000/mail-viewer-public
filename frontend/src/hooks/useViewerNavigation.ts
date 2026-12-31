import React, { useState, useEffect, useRef, useCallback } from 'react';
import {
  FolderInfo,
  SearchCondition,
  formatFolderDisplayName,
  getUrlFolder,
  getFolderQueryString,
} from '../types/mail';
import type { SortOrder } from './useMailSearch';

export interface UseViewerNavigationOptions {
  appName: string;
  singlePaneActive: boolean;
  isLoggedIn: boolean;
  folders: FolderInfo[];
  viewMode: 'list' | 'detail';
  setViewMode: React.Dispatch<React.SetStateAction<'list' | 'detail'>>;
  currentPage: number;
  totalPages: number;
  setCurrentPage: React.Dispatch<React.SetStateAction<number>>;
  activeQuery: string;
  activeSince: string;
  activeTarget: string;
  activeOffset: number;
  activeCondition: SearchCondition;
  searchSinceInput: string;
  sortOrder: SortOrder;
  resetSearchState: (options?: { hidePanel?: boolean; resetTarget?: boolean }) => void;
  resetListState: () => void;
  loadEmails: (
    folder?: string,
    page?: number,
    refresh?: boolean,
    query?: string,
    since?: string,
    target?: string,
    offset?: number,
    sort?: SortOrder,
    condition?: SearchCondition | string
  ) => Promise<void>;
  clearSelectionState: () => void;
  clearCheckedUids: () => void;
  clearDetailFetchTimer: () => void;
  clearDetailCache: () => void;
  backToList: () => void;
  loadFolderCounts: (isPolling?: boolean, isBackground?: boolean) => Promise<void>;
  dismissNewMailNotice: () => void;
  resetNewMailNotice: () => void;
  resetPollTimerRef: React.RefObject<(() => void) | null>;
}

/**
 * フォルダー遷移、ブラウザ履歴 (popstate)、ページタイトル、一覧スクロール復元、
 * ページング・再読み込み・新着通知からの遷移を統括するフック。
 */
export function useViewerNavigation({
  appName,
  singlePaneActive,
  isLoggedIn,
  folders,
  viewMode,
  setViewMode,
  currentPage,
  totalPages,
  setCurrentPage,
  activeQuery,
  activeSince,
  activeTarget,
  activeOffset,
  activeCondition,
  searchSinceInput,
  sortOrder,
  resetSearchState,
  resetListState,
  loadEmails,
  clearSelectionState,
  clearCheckedUids,
  clearDetailFetchTimer,
  clearDetailCache,
  backToList,
  loadFolderCounts,
  dismissNewMailNotice,
  resetNewMailNotice,
  resetPollTimerRef,
}: UseViewerNavigationOptions) {
  const [currentFolder, setCurrentFolder] = useState<string>(() => getUrlFolder() || 'INBOX');
  const listScrollRef = useRef<HTMLDivElement>(null);
  const savedListScrollTopRef = useRef<number>(0);

  const navCallbacksRef = useRef({
    setCurrentPage,
    clearSelectionState,
    clearCheckedUids,
    loadEmails,
    backToList,
  });
  navCallbacksRef.current = {
    setCurrentPage,
    clearSelectionState,
    clearCheckedUids,
    loadEmails,
    backToList,
  };

  // ブラウザの「戻る」「進む」ボタン（popstate）対応
  useEffect(() => {
    function handlePopState() {
      const urlFolder = getUrlFolder() || 'INBOX';
      if (urlFolder === 'INBOX' && urlFolder !== currentFolder) dismissNewMailNotice();

      if (singlePaneActive) {
        if (viewMode === 'detail') {
          navCallbacksRef.current.backToList();
        }
        if (urlFolder !== currentFolder) {
          setCurrentFolder(urlFolder);
          navCallbacksRef.current.setCurrentPage(1);
          navCallbacksRef.current.clearSelectionState();
          navCallbacksRef.current.clearCheckedUids();
          void navCallbacksRef.current.loadEmails(urlFolder, 1);
        }
      } else {
        setCurrentFolder(urlFolder);
        navCallbacksRef.current.setCurrentPage(1);
        navCallbacksRef.current.clearSelectionState();
        navCallbacksRef.current.clearCheckedUids();
        void navCallbacksRef.current.loadEmails(urlFolder, 1);
      }
    }

    window.addEventListener('popstate', handlePopState);
    return () => window.removeEventListener('popstate', handlePopState);
  }, [singlePaneActive, viewMode, currentFolder, dismissNewMailNotice]);

  // ページタイトル（document.title）の動的更新: フォルダ名と未読数を反映
  useEffect(() => {
    if (!isLoggedIn) {
      document.title = appName;
      return;
    }

    const folderInfo = folders.find((f) => f.fullName === currentFolder);
    const unreadCount = folderInfo?.unreadCount;
    const displayName = formatFolderDisplayName(currentFolder);
    if (unreadCount && unreadCount > 0) {
      document.title = `(${unreadCount}) ${displayName} - ${appName}`;
    } else {
      document.title = `${displayName} - ${appName}`;
    }
  }, [isLoggedIn, currentFolder, folders, appName]);

  // フォルダ・ページ・検索条件が変わったら一覧の保存スクロール位置をリセット
  useEffect(() => {
    savedListScrollTopRef.current = 0;
  }, [currentFolder, currentPage, activeQuery, activeSince, activeTarget, activeCondition]);

  // 単一ペイン（スマホ版・PC切替式）で一覧表示に戻った際に保存済みスクロール位置を復元
  useEffect(() => {
    if (
      (!singlePaneActive || viewMode === 'list') &&
      listScrollRef.current &&
      savedListScrollTopRef.current > 0
    ) {
      listScrollRef.current.scrollTop = savedListScrollTopRef.current;
    }
  }, [singlePaneActive, viewMode]);

  const handleListScroll = useCallback(
    (e: React.UIEvent<HTMLDivElement>) => {
      if (!singlePaneActive || viewMode === 'list') {
        savedListScrollTopRef.current = e.currentTarget.scrollTop;
      }
    },
    [singlePaneActive, viewMode]
  );

  function refreshEmails(clearCache: boolean = false) {
    resetPollTimerRef.current?.();
    // 2 ページ目以降や検索結果には新着が並ばないため、知らせを残す
    const showsNewMail =
      currentFolder === 'INBOX' && currentPage === 1 && !activeQuery && activeCondition === 'all';
    if (showsNewMail) resetNewMailNotice();
    void loadEmails(currentFolder, currentPage, clearCache);
    void loadFolderCounts();
  }

  /** 新着の帯から、受信箱の 1 ページ目を最新の状態で開く */
  const showNewMail = () => {
    if (currentFolder !== 'INBOX') {
      handleFolderChange('INBOX');
      return;
    }
    resetNewMailNotice();
    resetSearchState({ resetTarget: true });
    backToList();
    void loadEmails(currentFolder, 1, false, '', activeSince, 'header', 0, sortOrder, 'all');
    void loadFolderCounts();
  };

  function handleFolderChange(newFolder: string) {
    if (newFolder === currentFolder) return;
    if (newFolder === 'INBOX') dismissNewMailNotice();
    clearDetailCache();
    setCurrentFolder(newFolder);
    resetListState();
    clearSelectionState();
    clearCheckedUids();
    setViewMode('list');
    resetSearchState();
    const pathname = typeof window !== 'undefined' ? window.location.pathname : '';
    const newUrl = `${pathname}${getFolderQueryString(newFolder)}`;
    window.history.pushState({ folder: newFolder }, '', newUrl);
    void loadEmails(newFolder, 1, false, '', searchSinceInput, 'header', 0, sortOrder, 'all');
  }

  function resetToInitialView() {
    dismissNewMailNotice();
    clearDetailFetchTimer();
    clearDetailCache();
    setCurrentFolder('INBOX');
    resetListState();
    clearSelectionState();
    clearCheckedUids();
    setViewMode('list');
    resetSearchState({ hidePanel: true });
    const pathname = typeof window !== 'undefined' ? window.location.pathname : '';
    const newUrl = `${pathname}${getFolderQueryString('INBOX')}`;
    window.history.pushState({ folder: 'INBOX' }, '', newUrl);
    void loadEmails('INBOX', 1, false, '', searchSinceInput, 'header', 0, sortOrder, 'all');
  }

  function goToPage(targetPage: number) {
    if (targetPage < 1 || (totalPages > 0 && targetPage > totalPages)) return;
    setCurrentPage(targetPage);
    if (!singlePaneActive) {
      clearSelectionState();
    }
    clearCheckedUids();
    void loadEmails(
      currentFolder,
      targetPage,
      false,
      activeQuery,
      activeSince,
      activeTarget,
      activeOffset,
      sortOrder
    );
  }

  return {
    currentFolder,
    setCurrentFolder,
    listScrollRef,
    savedListScrollTopRef,
    handleListScroll,
    handleFolderChange,
    resetToInitialView,
    goToPage,
    refreshEmails,
    showNewMail,
  };
}
