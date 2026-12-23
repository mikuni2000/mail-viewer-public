'use client';

import React, { useState, useEffect, useRef, useCallback } from 'react';
import {
  FolderInfo,
  MailSummary,
  SearchCondition,
  isSentOrDraftsFolder,
  formatFolderDisplayName,
  getUrlFolder,
  getFolderQueryString,
} from '../types/mail';
import { useNetworkStatus } from '../utils/networkActivity';
import { useDomainInfo } from './useDomainInfo';
import { useAuthAccounts, ConfirmModalConfig } from './useAuthAccounts';
import { useAiMailAnalysis } from './useAiMailAnalysis';
import { useNewMailPolling } from './useNewMailPolling';
import { useMailBatchActions } from './useMailBatchActions';
import { useMailSearch, SortOrder } from './useMailSearch';
import { useMailListStream } from './useMailListStream';
import { useMailDetail } from './useMailDetail';
import { useMailSelection } from './useMailSelection';

export interface UseMailViewerOptions {
  appName: string;
  isSinglePane?: boolean;
  isMobile?: boolean;
}

export function useMailViewer({
  appName,
  isSinglePane = false,
  isMobile = false,
}: UseMailViewerOptions) {
  const singlePaneActive = isSinglePane || isMobile;

  // フォルダー状態
  const [folders, setFolders] = useState<FolderInfo[]>([]);
  const [foldersLoading, setFoldersLoading] = useState<boolean>(false);
  const foldersLoadingRef = useRef<boolean>(false);
  const backgroundStatus = useNetworkStatus();
  const [currentFolder, setCurrentFolder] = useState<string>(() => getUrlFolder() || 'INBOX');
  const currentFolderInfo = folders.find((f) => f.fullName === currentFolder);
  const isSentOrDraft = isSentOrDraftsFolder(currentFolder, currentFolderInfo?.role);

  const listScrollRef = useRef<HTMLDivElement>(null);
  const savedListScrollTopRef = useRef<number>(0);

  // 共通UXフィードバック（トースト・確認）
  const toastIdRef = useRef(0);
  const [toast, setToast] = useState<{
    id?: number;
    message: string;
    type?: 'info' | 'success' | 'warning' | 'error';
  } | null>(null);

  const showToast = useCallback(
    (message: string, type: 'info' | 'success' | 'warning' | 'error' = 'info') => {
      setToast({ id: ++toastIdRef.current, message, type });
    },
    []
  );

  const [confirmModalConfig, setConfirmModalConfig] = useState<ConfirmModalConfig | null>(null);

  // 循環コールバック用の遅延参照ブリッジ
  const flushPendingSingleActionsRef = useRef<() => Promise<void>>(async () => {});
  const flushPendingMoveAndDispatchRef = useRef<() => Promise<void>>(async () => {});
  const replenishFromPrefetchRef = useRef<
    (baseList: MailSummary[], targetSize?: number) => MailSummary[]
  >((baseList) => baseList);
  const loadFoldersRef = useRef<() => Promise<void>>(async () => {});
  const loadEmailsRef = useRef<
    (
      folder?: string,
      page?: number,
      refresh?: boolean,
      query?: string,
      since?: string,
      target?: string,
      offset?: number,
      sort?: SortOrder,
      condition?: SearchCondition | string
    ) => Promise<void>
  >(async () => {});
  const clearDetailFetchTimerRef = useRef<() => void>(() => {});
  const clearDetailCacheRef = useRef<() => void>(() => {});
  const setCheckedUidsRef = useRef<React.Dispatch<React.SetStateAction<Set<number>>>>(() => {});
  const setContextMenuPosRef = useRef<
    React.Dispatch<React.SetStateAction<{ x: number; y: number } | null>>
  >(() => {});
  const resetViewerContextRef = useRef<(mode: 'accountReset' | 'logout') => void>(() => {});
  const handleFolderChangeRef = useRef<(newFolder: string) => void>(() => {});
  const resetTrackingRefs = useRef<{
    clearUidNext: () => void;
    resetInitial: () => void;
    clearNotice: () => void;
    clearLastPolledAt: () => void;
  }>({
    clearUidNext: () => {},
    resetInitial: () => {},
    clearNotice: () => {},
    clearLastPolledAt: () => {},
  });

  const dispatchClearDetailFetchTimer = useCallback(() => {
    clearDetailFetchTimerRef.current();
  }, []);

  const dispatchClearDetailCache = useCallback(() => {
    clearDetailCacheRef.current();
  }, []);

  const dispatchLoadFolders = useCallback(() => loadFoldersRef.current(), []);

  const dispatchSetCheckedUids: React.Dispatch<React.SetStateAction<Set<number>>> = useCallback(
    (value) => {
      setCheckedUidsRef.current(value);
    },
    []
  );

  const dispatchSetContextMenuPos: React.Dispatch<
    React.SetStateAction<{ x: number; y: number } | null>
  > = useCallback((value) => {
    setContextMenuPosRef.current(value);
  }, []);

  // 認証 & マルチアカウント管理フック
  const auth = useAuthAccounts({
    showToast,
    setConfirmModalConfig,
    onAuthenticatedLoad: (folder) => {
      void loadFoldersRef.current();
      setCurrentFolder(folder);
      void loadEmailsRef.current(folder, 1);
    },
    onAccountContextReset: () => {
      resetViewerContextRef.current('accountReset');
    },
    onLogoutCleanup: () => {
      resetViewerContextRef.current('logout');
    },
  });

  // ポーリング・新着検知・フォルダー CRUD フック
  const polling = useNewMailPolling({
    isMobile,
    isLoggedIn: auth.isLoggedIn,
    currentFolder,
    folders,
    setFolders,
    setFoldersLoading,
    foldersLoadingRef,
    authFetch: auth.authFetch,
    showToast,
    flushPendingMoveAndDispatch: () => flushPendingMoveAndDispatchRef.current(),
    onFolderChange: (folder) => handleFolderChangeRef.current(folder),
    onLoadFolderFirstPage: (folder) => {
      void loadEmailsRef.current(folder, 1);
    },
  });

  loadFoldersRef.current = polling.loadFolders;
  resetTrackingRefs.current = {
    clearUidNext: () => polling.uidNextMapRef.current.clear(),
    resetInitial: polling.resetInitialNewMailTracking,
    clearNotice: () => polling.setNewMailNotice(null),
    clearLastPolledAt: () => polling.setLastPolledAt(null),
  };

  // 検索・ソートフック
  const search = useMailSearch({
    onApplySearch: ({ query, since, target, offset, sort, condition, resetViewMode }) => {
      list.setCurrentPage(1);
      detailState.clearSelectionState();
      if (resetViewMode) {
        detailState.setViewMode('list');
      }
      selection.clearCheckedUids();
      void list.loadEmails(currentFolder, 1, false, query, since, target, offset, sort, condition);
    },
  });

  // メール一覧ストリーミング・ページングフック
  const list = useMailListStream({
    authFetch: auth.authFetch,
    handleAuthRequiredError: auth.handleAuthRequiredError,
    currentFolder,
    activeQuery: search.activeQuery,
    activeSince: search.activeSince,
    activeTarget: search.activeTarget,
    activeOffset: search.activeOffset,
    sortOrder: search.sortOrder,
    activeCondition: search.activeCondition,
    setFolders,
    setCheckedUids: dispatchSetCheckedUids,
    setSortSupported: search.setSortSupported,
    clearDetailFetchTimer: dispatchClearDetailFetchTimer,
    clearDetailCache: dispatchClearDetailCache,
    loadFolders: dispatchLoadFolders,
    flushPendingSingleActionsRef,
    replenishFromPrefetchRef,
    listScrollRef,
    savedListScrollTopRef,
  });

  loadEmailsRef.current = list.loadEmails;

  // メール詳細・0ms プリレンダリングフック
  const detailState = useMailDetail({
    singlePaneActive,
    currentFolder,
    folders,
    setFolders,
    emailsRef: list.emailsRef,
    setEmails: list.setEmails,
    prefetchedEmailsRef: list.prefetchedEmailsRef,
    authFetch: auth.authFetch,
    setCheckedUids: dispatchSetCheckedUids,
    setContextMenuPos: dispatchSetContextMenuPos,
    inFlightMovePromisesRef: polling.inFlightMovePromisesRef,
  });

  clearDetailFetchTimerRef.current = detailState.clearDetailFetchTimer;
  clearDetailCacheRef.current = detailState.clearDetailCache;

  // チェックボックス選択・キーボード移動・右クリックメニューフック
  const selection = useMailSelection({
    emails: list.emails,
    emailsRef: list.emailsRef,
    selectedUidRef: detailState.selectedUidRef,
    setSelectedUid: detailState.setSelectedUid,
    currentFolder,
    selectEmail: detailState.selectEmail,
  });

  setCheckedUidsRef.current = selection.setCheckedUids;
  setContextMenuPosRef.current = selection.setContextMenuPos;

  // 送信元ドメイン登録情報 (RDAP / WHOIS)
  const { authDomainInfo, authDomainLoading, shouldShowDomainAge } = useDomainInfo(
    detailState.detail,
    isSentOrDraft
  );

  // AI 分析フック
  const aiAnalysis = useAiMailAnalysis({
    authFetch: auth.authFetch,
    currentFolder,
    showToast,
    onAnalysisSuccess: (uid, summary) => {
      list.setEmails((prev) =>
        prev.map((m) => (m.uid === uid ? { ...m, aiAnalysisSummary: summary } : m))
      );
      detailState.setDetail((prev) =>
        prev && prev.uid === uid ? { ...prev, aiAnalysisSummary: summary } : prev
      );
      detailState.updateCachedDetailAiSummary(uid, summary);
    },
  });

  resetViewerContextRef.current = (mode) => {
    if (mode === 'accountReset') {
      detailState.clearDetailCache();
      resetTrackingRefs.current.clearUidNext();
      resetTrackingRefs.current.resetInitial();
      detailState.clearSelectionState();
      selection.clearCheckedUids();
      detailState.setViewMode('list');
      search.resetSearchState();

      setCurrentFolder('INBOX');
      const pathname = typeof window !== 'undefined' ? window.location.pathname : '';
      const newUrl = `${pathname}${getFolderQueryString('INBOX')}`;
      window.history.pushState({ folder: 'INBOX' }, '', newUrl);

      void loadFoldersRef.current();
      void list.loadEmails(
        'INBOX',
        1,
        false,
        '',
        search.searchSinceInput,
        'header',
        0,
        search.sortOrder,
        'all'
      );
      return;
    }

    setFolders([]);
    list.resetListState({ clearPageMeta: true });
    detailState.setViewMode('list');
    detailState.clearSelectionState();
    selection.clearCheckedUids();
    search.resetSearchState();
    detailState.clearDetailCache();
    resetTrackingRefs.current.clearNotice();
    resetTrackingRefs.current.clearLastPolledAt();
    resetTrackingRefs.current.clearUidNext();
    resetTrackingRefs.current.resetInitial();
  };

  // 1. 初期ロード（認証状態の確認）
  useEffect(() => {
    void auth.checkAuthStatus();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // 2. ブラウザの「戻る」「進む」ボタン（popstate）対応
  useEffect(() => {
    function handlePopState() {
      const urlFolder = getUrlFolder() || 'INBOX';

      if (singlePaneActive) {
        if (detailState.viewMode === 'detail') {
          detailState.backToList();
        }
        if (urlFolder !== currentFolder) {
          setCurrentFolder(urlFolder);
          list.setCurrentPage(1);
          detailState.clearSelectionState();
          selection.clearCheckedUids();
          void list.loadEmails(urlFolder, 1);
        }
      } else {
        setCurrentFolder(urlFolder);
        list.setCurrentPage(1);
        detailState.clearSelectionState();
        selection.clearCheckedUids();
        void list.loadEmails(urlFolder, 1);
      }
    }

    window.addEventListener('popstate', handlePopState);
    return () => window.removeEventListener('popstate', handlePopState);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [singlePaneActive, detailState.viewMode, currentFolder]);

  // 3. ページタイトル（document.title）の動的更新: フォルダ名と未読数を反映
  useEffect(() => {
    if (!auth.isLoggedIn) {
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
  }, [auth.isLoggedIn, currentFolder, folders, appName]);

  function refreshEmails(clearCache: boolean = false) {
    polling.resetPollTimerRef.current?.();
    polling.setNewMailFolders((prev) => prev.filter((f) => f !== currentFolder));
    void list.loadEmails(currentFolder, list.currentPage, clearCache);
    void polling.loadFolderCounts(false, true);
  }

  const refreshFromNewMailNotice = () => {
    polling.setNewMailNotice(null);
    polling.setNewMailFolders((prev) => prev.filter((f) => f !== currentFolder));
    search.resetSearchState({ resetTarget: true });
    detailState.backToList();
    void list.loadEmails(
      currentFolder,
      1,
      false,
      '',
      search.activeSince,
      'header',
      0,
      search.sortOrder,
      'all'
    );
    void polling.loadFolderCounts();
  };

  const navigateToFolderFromNotice = (targetFolder: string) => {
    polling.setNewMailNotice(null);
    handleFolderChange(targetFolder);
  };

  function handleFolderChange(newFolder: string) {
    if (newFolder === currentFolder) return;
    polling.setNewMailFolders((prev) => prev.filter((f) => f !== newFolder));
    detailState.clearDetailCache();
    setCurrentFolder(newFolder);
    list.resetListState();
    detailState.clearSelectionState();
    selection.clearCheckedUids();
    detailState.setViewMode('list');
    search.resetSearchState();
    const pathname = typeof window !== 'undefined' ? window.location.pathname : '';
    const newUrl = `${pathname}${getFolderQueryString(newFolder)}`;
    window.history.pushState({ folder: newFolder }, '', newUrl);
    void list.loadEmails(
      newFolder,
      1,
      false,
      '',
      search.searchSinceInput,
      'header',
      0,
      search.sortOrder,
      'all'
    );
  }
  handleFolderChangeRef.current = handleFolderChange;

  function resetToInitialView() {
    detailState.clearDetailFetchTimer();
    detailState.clearDetailCache();
    setCurrentFolder('INBOX');
    list.resetListState();
    detailState.selectedUidRef.current = null;
    detailState.clearSelectionState();
    selection.clearCheckedUids();
    detailState.setViewMode('list');
    search.resetSearchState({ hidePanel: true });
    const pathname = typeof window !== 'undefined' ? window.location.pathname : '';
    const newUrl = `${pathname}${getFolderQueryString('INBOX')}`;
    window.history.pushState({ folder: 'INBOX' }, '', newUrl);
    void list.loadEmails(
      'INBOX',
      1,
      false,
      '',
      search.searchSinceInput,
      'header',
      0,
      search.sortOrder,
      'all'
    );
  }

  // ページ切り替え
  function goToPage(targetPage: number) {
    if (targetPage < 1 || (list.totalPages > 0 && targetPage > list.totalPages)) return;
    list.setCurrentPage(targetPage);
    if (!singlePaneActive) {
      detailState.clearSelectionState();
    }
    selection.clearCheckedUids();
    void list.loadEmails(
      currentFolder,
      targetPage,
      false,
      search.activeQuery,
      search.activeSince,
      search.activeTarget,
      search.activeOffset,
      search.sortOrder
    );
  }

  // バッチ操作・単発アクションフック
  const batchActions = useMailBatchActions({
    authFetch: auth.authFetch,
    showToast,
    folders,
    setFolders,
    currentFolder,
    currentPage: list.currentPage,
    pageSize: list.pageSize,
    totalMessages: list.totalMessages,
    setTotalMessages: list.setTotalMessages,
    checkedUids: selection.checkedUids,
    setCheckedUids: selection.setCheckedUids,
    emails: list.emails,
    setEmails: list.setEmails,
    detail: detailState.detail,
    setDetail: detailState.setDetail,
    setSelectedUid: detailState.setSelectedUid,
    viewMode: detailState.viewMode,
    setViewMode: detailState.setViewMode,
    emailsRef: list.emailsRef,
    prefetchedEmailsRef: list.prefetchedEmailsRef,
    removedUidsRef: list.removedUidsRef,
    selectedUidRef: detailState.selectedUidRef,
    mailDetailCacheRef: detailState.mailDetailCacheRef,
    clearDetailFetchTimer: detailState.clearDetailFetchTimer,
    trackMovePromise: polling.trackMovePromise,
    selectEmail: detailState.selectEmail,
    loadEmails: list.loadEmails,
    loadFolders: polling.loadFolders,
    loadFolderCounts: polling.loadFolderCounts,
  });

  flushPendingSingleActionsRef.current = batchActions.flushPendingSingleActions;
  flushPendingMoveAndDispatchRef.current = batchActions.flushPendingMoveAndDispatch;
  replenishFromPrefetchRef.current = batchActions.replenishFromPrefetch;

  // フォルダ・ページ・検索条件が変わったら一覧の保存スクロール位置をリセット
  useEffect(() => {
    savedListScrollTopRef.current = 0;
  }, [
    currentFolder,
    list.currentPage,
    search.activeQuery,
    search.activeSince,
    search.activeTarget,
    search.activeCondition,
  ]);

  // 単一ペイン（スマホ版・PC切替式）で一覧表示に戻った際に保存済みスクロール位置を復元
  useEffect(() => {
    if (
      (!singlePaneActive || detailState.viewMode === 'list') &&
      listScrollRef.current &&
      savedListScrollTopRef.current > 0
    ) {
      listScrollRef.current.scrollTop = savedListScrollTopRef.current;
    }
  }, [singlePaneActive, detailState.viewMode]);

  const handleListScroll = useCallback(
    (e: React.UIEvent<HTMLDivElement>) => {
      if (!singlePaneActive || detailState.viewMode === 'list') {
        savedListScrollTopRef.current = e.currentTarget.scrollTop;
      }
    },
    [singlePaneActive, detailState.viewMode]
  );

  return {
    isLoggedIn: auth.isLoggedIn,
    authChecked: auth.authChecked,
    currentUsername: auth.currentUsername,
    servers: auth.servers,
    accounts: auth.accounts,
    activeAccountId: auth.activeAccountId,
    selectedServerId: auth.selectedServerId,
    setSelectedServerId: auth.setSelectedServerId,
    isAddAccountOpen: auth.isAddAccountOpen,
    setIsAddAccountOpen: auth.setIsAddAccountOpen,
    addAccountServerId: auth.addAccountServerId,
    setAddAccountServerId: auth.setAddAccountServerId,
    addAccountUsername: auth.addAccountUsername,
    setAddAccountUsername: auth.setAddAccountUsername,
    addAccountPassword: auth.addAccountPassword,
    setAddAccountPassword: auth.setAddAccountPassword,
    addAccountLoading: auth.addAccountLoading,
    addAccountError: auth.addAccountError,
    handleSwitchAccount: auth.handleSwitchAccount,
    handleRemoveAccount: auth.handleRemoveAccount,
    handleAddAccount: auth.handleAddAccount,
    usernameInput: auth.usernameInput,
    setUsernameInput: auth.setUsernameInput,
    passwordInput: auth.passwordInput,
    setPasswordInput: auth.setPasswordInput,
    loginLoading: auth.loginLoading,
    loginError: auth.loginError,
    folders,
    foldersLoading,
    currentFolder,
    isSentOrDraft,
    currentPage: list.currentPage,
    totalMessages: list.totalMessages,
    totalPages: list.totalPages,
    hasPrevious: list.hasPrevious,
    hasNext: list.hasNext,
    startItem: list.startItem,
    endItem: list.endItem,
    emails: list.emails,
    emailsLoading: list.emailsLoading,
    emailsStreaming: list.emailsStreaming,
    emailsError: list.emailsError,
    viewMode: detailState.viewMode,
    setViewMode: detailState.setViewMode,
    selectedUid: detailState.selectedUid,
    detail: detailState.detail,
    detailLoading: detailState.detailLoading,
    detailError: detailState.detailError,
    showRawHeaders: detailState.showRawHeaders,
    setShowRawHeaders: detailState.setShowRawHeaders,
    bodyFormat: detailState.bodyFormat,
    setBodyFormat: detailState.setBodyFormat,
    hasBothParts: detailState.hasBothParts,
    currentFormat: detailState.currentFormat,
    authDomainInfo,
    authDomainLoading,
    shouldShowDomainAge,
    showSearchPanel: search.showSearchPanel,
    setShowSearchPanel: search.setShowSearchPanel,
    toggleSearchPanel: search.toggleSearchPanel,
    searchQueryInput: search.searchQueryInput,
    setSearchQueryInput: search.setSearchQueryInput,
    searchSinceInput: search.searchSinceInput,
    setSearchSinceInput: search.setSearchSinceInput,
    searchTargetInput: search.searchTargetInput,
    setSearchTargetInput: search.setSearchTargetInput,
    searchConditionInput: search.searchConditionInput,
    setSearchConditionInput: search.setSearchConditionInput,
    activeQuery: search.activeQuery,
    activeSince: search.activeSince,
    activeTarget: search.activeTarget,
    activeOffset: search.activeOffset,
    activeCondition: search.activeCondition,
    sortOrder: search.sortOrder,
    setSortOrder: search.setSortOrder,
    handleSortChange: search.handleSortChange,
    sortSupported: search.sortSupported,
    checkedUids: selection.checkedUids,
    isAllChecked: selection.isAllChecked,
    isPartiallyChecked: selection.isPartiallyChecked,
    contextMenuPos: selection.contextMenuPos,
    handleMailContextMenu: selection.handleMailContextMenu,
    closeContextMenu: selection.closeContextMenu,
    listScrollRef,
    handleListScroll,
    detailScrollRef: detailState.detailScrollRef,
    handleFolderChange,
    resetToInitialView,
    handleLogin: auth.handleLogin,
    handleOAuthLogin: auth.handleOAuthLogin,
    oauthProviders: auth.oauthProviders,
    appLoggedIn: auth.appLoggedIn,
    appUser: auth.appUser,
    handleLogout: auth.handleLogout,
    loadEmails: list.loadEmails,
    refreshEmails,
    handleSearchSubmit: search.handleSearchSubmit,
    handlePeriodPrev: search.handlePeriodPrev,
    handlePeriodNext: search.handlePeriodNext,
    handleSearchClear: search.handleSearchClear,
    goToPage,
    selectEmail: detailState.selectEmail,
    backToList: detailState.backToList,
    toggleCheck: selection.toggleCheck,
    toggleFlagged: batchActions.toggleFlagged,
    markCheckedAsSeen: batchActions.markCheckedAsSeen,
    deleteEmail: batchActions.deleteEmail,
    deleteCheckedEmails: batchActions.deleteCheckedEmails,
    moveEmails: batchActions.moveEmails,
    handleDispatchEmails: batchActions.handleDispatchEmails,
    handleMoveEmails: batchActions.handleMoveEmails,
    handleDeleteEmails: batchActions.handleDeleteEmails,
    handleBatchDispatchAll: batchActions.handleBatchDispatchAll,
    handleEmptyFolderAll: batchActions.handleEmptyFolderAll,
    handleMarkFolderSeen: batchActions.handleMarkFolderSeen,
    handleUploadEml: polling.handleUploadEml,
    toast,
    setToast,
    showToast,
    confirmModalConfig,
    setConfirmModalConfig,
    batchModalConfig: batchActions.batchModalConfig,
    setBatchModalConfig: batchActions.setBatchModalConfig,
    handleSelectAll: selection.handleSelectAll,
    loadFolders: polling.loadFolders,
    loadFolderCounts: polling.loadFolderCounts,
    handleCreateFolder: polling.handleCreateFolder,
    handleRenameFolder: polling.handleRenameFolder,
    handleDeleteFolder: polling.handleDeleteFolder,
    newMailNotice: polling.newMailNotice,
    newMailFolders: polling.newMailFolders,
    dismissNewMailNotice: polling.dismissNewMailNotice,
    refreshFromNewMailNotice,
    navigateToFolderFromNotice,
    lastPolledAt: polling.lastPolledAt,
    quota: polling.quota,
    backgroundStatus,
    desktopNotificationEnabled: polling.desktopNotificationEnabled,
    toggleDesktopNotification: polling.toggleDesktopNotification,
    handleMailClick: selection.handleMailClick,
    handleListArrowKey: selection.handleListArrowKey,
    aiAnalysisEnabled: auth.aiAnalysisEnabled,
    ...aiAnalysis,
  };
}
