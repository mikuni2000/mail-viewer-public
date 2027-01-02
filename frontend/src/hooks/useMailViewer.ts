import React, { useEffect, useRef, useCallback } from 'react';
import {
  MailSummary,
  SearchCondition,
  isSentOrDraftsFolder,
  getUrlFolder,
  getFolderQueryString,
} from '../types/mail';
import { clearAccountQueries } from '../api/queryClient';
import { clearNetworkLogs, useNetworkStatus } from '../utils/networkActivity';
import { useToast } from './useToast';
import { useFolderState } from './useFolderState';
import { useDomainInfo } from './useDomainInfo';
import { useAuthAccounts } from './useAuthAccounts';
import { useAiMailAnalysis } from './useAiMailAnalysis';
import { useNewMailPolling } from './useNewMailPolling';
import { useMailBatchActions } from './useMailBatchActions';
import { useMailSearch, SortOrder } from './useMailSearch';
import { useMailListStream } from './useMailListStream';
import { useMailDetail } from './useMailDetail';
import { useMailSelection } from './useMailSelection';
import { useMailTriage } from './useMailTriage';
import { useViewerNavigation } from './useViewerNavigation';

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

  const { folders, setFolders, foldersLoading, setFoldersLoading, foldersLoadingRef } =
    useFolderState();
  const { toast, setToast, showToast, confirmModalConfig, setConfirmModalConfig } = useToast();
  const backgroundStatus = useNetworkStatus();

  const initialFolderRef = useRef<string>(getUrlFolder() || 'INBOX');
  const currentFolderRef = useRef<string>(initialFolderRef.current);
  const listScrollRefProxy = useRef<HTMLDivElement>(null);
  const savedListScrollTopRefProxy = useRef<number>(0);

  // 循環コールバック用の遅延参照ブリッジ
  const flushPendingSingleActionsRef = useRef<() => Promise<unknown>>(async () => {});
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
  const setCurrentFolderRef = useRef<React.Dispatch<React.SetStateAction<string>>>(() => {});
  const setCheckedUidsRef = useRef<React.Dispatch<React.SetStateAction<Set<number>>>>(() => {});
  const setContextMenuPosRef = useRef<
    React.Dispatch<React.SetStateAction<{ x: number; y: number } | null>>
  >(() => {});
  const resetViewerContextRef = useRef<(mode: 'accountReset' | 'logout') => void>(() => {});
  const handleFolderChangeRef = useRef<(newFolder: string) => void>(() => {});
  const resetTrackingRefs = useRef<{
    clearNotice: () => void;
  }>({
    clearNotice: () => {},
  });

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
      currentFolderRef.current = folder;
      setCurrentFolderRef.current(folder);
      void loadEmailsRef.current(folder, 1);
    },
    onBeforeAccountChange: () => flushPendingSingleActionsRef.current(),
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
    activeAccountId: auth.activeAccountId,
    currentFolder: currentFolderRef.current,
    folders,
    setFolders,
    setFoldersLoading,
    foldersLoadingRef,
    showToast,
    flushPendingSingleActions: () => flushPendingSingleActionsRef.current(),
    onFolderChange: (folder) => handleFolderChangeRef.current(folder),
    onLoadFolderFirstPage: (folder) => {
      void loadEmailsRef.current(folder, 1);
    },
  });

  loadFoldersRef.current = polling.loadFolders;
  resetTrackingRefs.current = {
    clearNotice: polling.resetNewMailNotice,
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
      void list.loadEmails(
        currentFolderRef.current,
        1,
        false,
        query,
        since,
        target,
        offset,
        sort,
        condition
      );
    },
  });

  // メール一覧ストリーミング・ページングフック
  const list = useMailListStream({
    currentFolder: currentFolderRef.current,
    activeQuery: search.activeQuery,
    activeSince: search.activeSince,
    activeTarget: search.activeTarget,
    activeOffset: search.activeOffset,
    sortOrder: search.sortOrder,
    activeCondition: search.activeCondition,
    setFolders,
    setCheckedUids: dispatchSetCheckedUids,
    setSortSupported: search.setSortSupported,
    loadFolders: dispatchLoadFolders,
    flushPendingSingleActionsRef,
    replenishFromPrefetchRef,
    listScrollRef: listScrollRefProxy,
    savedListScrollTopRef: savedListScrollTopRefProxy,
  });

  loadEmailsRef.current = list.loadEmails;

  // メール詳細・0ms プリレンダリングフック
  const detailState = useMailDetail({
    singlePaneActive,
    currentFolder: currentFolderRef.current,
    folders,
    setFolders,
    emailsRef: list.emailsRef,
    setEmails: list.setEmails,
    prefetchedEmailsRef: list.prefetchedEmailsRef,
    setCheckedUids: dispatchSetCheckedUids,
    setContextMenuPos: dispatchSetContextMenuPos,
    inFlightMovePromisesRef: polling.inFlightMovePromisesRef,
  });

  // チェックボックス選択・キーボード移動・右クリックメニューフック
  const selection = useMailSelection({
    emails: list.emails,
    emailsRef: list.emailsRef,
    selectedUidRef: detailState.selectedUidRef,
    setSelectedUid: detailState.setSelectedUid,
    currentFolder: currentFolderRef.current,
    selectEmail: detailState.selectEmail,
  });

  setCheckedUidsRef.current = selection.setCheckedUids;
  setContextMenuPosRef.current = selection.setContextMenuPos;

  // ナビゲーション・履歴・タイトル・スクロール管理フック
  const navigation = useViewerNavigation({
    appName,
    singlePaneActive,
    isLoggedIn: auth.isLoggedIn,
    folders,
    viewMode: detailState.viewMode,
    setViewMode: detailState.setViewMode,
    currentPage: list.currentPage,
    totalPages: list.totalPages,
    setCurrentPage: list.setCurrentPage,
    activeQuery: search.activeQuery,
    activeSince: search.activeSince,
    activeTarget: search.activeTarget,
    activeOffset: search.activeOffset,
    activeCondition: search.activeCondition,
    searchSinceInput: search.searchSinceInput,
    sortOrder: search.sortOrder,
    resetSearchState: search.resetSearchState,
    resetListState: list.resetListState,
    loadEmails: list.loadEmails,
    clearSelectionState: detailState.clearSelectionState,
    clearCheckedUids: selection.clearCheckedUids,
    clearDetailCache: detailState.clearDetailCache,
    backToList: detailState.backToList,
    loadFolderCounts: polling.loadFolderCounts,
    dismissNewMailNotice: polling.dismissNewMailNotice,
    resetNewMailNotice: polling.resetNewMailNotice,
    resetPollTimerRef: polling.resetPollTimerRef,
  });

  currentFolderRef.current = navigation.currentFolder;
  setCurrentFolderRef.current = navigation.setCurrentFolder;
  handleFolderChangeRef.current = navigation.handleFolderChange;

  const currentFolder = navigation.currentFolder;
  const currentFolderInfo = folders.find((f) => f.fullName === currentFolder);
  const isSentOrDraft = isSentOrDraftsFolder(currentFolder, currentFolderInfo?.role);

  // 送信元ドメイン登録情報 (RDAP / WHOIS)
  const { authDomainInfo, authDomainLoading, shouldShowDomainAge } = useDomainInfo(
    detailState.detail,
    isSentOrDraft
  );

  // AI 分析フック
  const aiAnalysis = useAiMailAnalysis({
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

  // バッチ操作・単発アクションフック
  const batchActions = useMailBatchActions({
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
    viewMode: detailState.viewMode,
    setViewMode: detailState.setViewMode,
    emailsRef: list.emailsRef,
    prefetchedEmailsRef: list.prefetchedEmailsRef,
    removedUidsRef: list.removedUidsRef,
    selectedUidRef: detailState.selectedUidRef,
    clearSelectionState: detailState.clearSelectionState,
    trackMovePromise: polling.trackMovePromise,
    selectEmail: detailState.selectEmail,
    loadEmails: list.loadEmails,
    loadFolders: polling.loadFolders,
    loadFolderCounts: polling.loadFolderCounts,
    backToList: detailState.backToList,
  });

  // 1 件ずつ処理して次へ進むフック
  const triage = useMailTriage({
    contextKey: `${auth.activeAccountId}:${currentFolder}`,
    currentFolder,
    currentPage: list.currentPage,
    pageSize: list.pageSize,
    totalMessages: list.totalMessages,
    emailsLoading: list.emailsLoading,
    emailsStreaming: list.emailsStreaming,
    emailsRef: list.emailsRef,
    selectedUidRef: detailState.selectedUidRef,
    selectEmail: detailState.selectEmail,
    backToList: detailState.backToList,
    loadEmails: list.loadEmails,
    handleDeleteEmails: batchActions.handleDeleteEmails,
    flushPendingSingleActions: batchActions.flushPendingSingleActions,
    dispatchSingleEmail: batchActions.dispatchSingleEmail,
    showToast,
  });

  flushPendingSingleActionsRef.current = batchActions.flushPendingSingleActions;
  replenishFromPrefetchRef.current = batchActions.replenishFromPrefetch;

  resetViewerContextRef.current = (mode) => {
    clearAccountQueries();
    resetTrackingRefs.current.clearNotice();
    if (mode === 'accountReset') {
      detailState.clearSelectionState();
      selection.clearCheckedUids();
      detailState.setViewMode('list');
      search.resetSearchState();

      currentFolderRef.current = 'INBOX';
      navigation.setCurrentFolder('INBOX');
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

    // 通信ログの URL には検索キーワードやフォルダー名が含まれるため、次の利用者に残さない
    clearNetworkLogs();
    list.resetListState();
    detailState.setViewMode('list');
    detailState.clearSelectionState();
    selection.clearCheckedUids();
    search.resetSearchState();
  };

  // 初期ロード（認証状態の確認）
  useEffect(() => {
    void auth.checkAuthStatus();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // navigation 側の listScrollRef と list 側で参照する proxy を同期
  useEffect(() => {
    listScrollRefProxy.current = navigation.listScrollRef.current;
  });
  savedListScrollTopRefProxy.current = navigation.savedListScrollTopRef.current;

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
    listScrollRef: navigation.listScrollRef,
    handleListScroll: navigation.handleListScroll,
    detailScrollRef: detailState.detailScrollRef,
    handleFolderChange: navigation.handleFolderChange,
    resetToInitialView: navigation.resetToInitialView,
    handleLogin: auth.handleLogin,
    handleOAuthLogin: auth.handleOAuthLogin,
    oauthProviders: auth.oauthProviders,
    appLoggedIn: auth.appLoggedIn,
    appUser: auth.appUser,
    handleLogout: auth.handleLogout,
    loadEmails: list.loadEmails,
    reloadKeepingSelection: list.reloadKeepingSelection,
    refreshEmails: navigation.refreshEmails,
    handleSearchSubmit: search.handleSearchSubmit,
    handlePeriodPrev: search.handlePeriodPrev,
    handlePeriodNext: search.handlePeriodNext,
    handleSearchClear: search.handleSearchClear,
    goToPage: navigation.goToPage,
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
    dismissNewMailNotice: polling.dismissNewMailNotice,
    showNewMail: navigation.showNewMail,
    quota: polling.quota,
    backgroundStatus,
    desktopNotificationEnabled: polling.desktopNotificationEnabled,
    toggleDesktopNotification: polling.toggleDesktopNotification,
    handleMailClick: selection.handleMailClick,
    handleListArrowKey: selection.handleListArrowKey,
    aiAnalysisEnabled: auth.aiAnalysisEnabled,
    ...triage,
    ...aiAnalysis,
  };
}

export type MailViewerState = ReturnType<typeof useMailViewer>;
