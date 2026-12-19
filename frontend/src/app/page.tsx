'use client';

import React, { useState, useEffect } from 'react';
import Link from 'next/link';
import {
  buildFolderUrl,
  getAuthBgClass,
  isTrashFolder,
} from '../types/mail';
import { useAppearance } from '../hooks/useAppearance';
import { useMailViewer } from '../hooks/useMailViewer';
import { usePaneResizer } from '../hooks/usePaneResizer';
import { SearchPanel } from '../components/mail/SearchPanel';
import { DetailRecipientsBox } from '../components/mail/DetailRecipientsBox';
import { DetailSenderBox } from '../components/mail/DetailSenderBox';
import { MailListSubToolbar } from '../components/mail/MailListSubToolbar';
import { MailListContent } from '../components/mail/MailListContent';
import { AppStatusBar } from '../components/mail/AppStatusBar';
import { RawHeadersPanel } from '../components/mail/RawHeadersSection';
import { MailBodyArea } from '../components/mail/MailBodyArea';
import { MailContextMenu } from '../components/menu/ActionMenu';
import { FolderActionMenu } from '../components/menu/FolderActionMenu';
import { AttachmentList } from '../components/mail/AttachmentList';
import { MailViewerModals } from '../components/modals/MailViewerModals';
import { NetworkLogModal } from '../components/modals/NetworkLogModal';
import { DetailActionBar, DetailActionMenu } from '../components/mail/DetailActionBar';
import { useComposeController } from '../hooks/useComposeController';
import { HamburgerMenu } from '../components/menu/HamburgerMenu';
import { LoginScreen } from '../components/auth/LoginScreen';
import {
  AppLogoIcon,
  SearchIcon,
  ComposeIcon,
  RefreshIcon,
} from '../components/common/MailIcons';

const MOBILE_UA_REGEX = /Android|iPhone|iPod|BlackBerry|IEMobile|Opera Mini/i;

export default function MailApp() {
  const [pcScale, setPcScale] = useState<number>(1);
  const [isNetworkLogOpen, setIsNetworkLogOpen] = useState<boolean>(false);
  useEffect(() => {
    let shouldScaleForMobile = MOBILE_UA_REGEX.test(navigator.userAgent);
    if (!shouldScaleForMobile) {
      try {
        shouldScaleForMobile =
          sessionStorage.getItem('mail_viewer_force_pc') === '1' && navigator.maxTouchPoints > 0;
      } catch {
        // sessionStorage 参照不可時はスケールしない
      }
    }
    if (!shouldScaleForMobile) {
      setPcScale(1);
      return;
    }

    const PC_BASE_WIDTH = 960;
    const updateScale = () => {
      const w = window.innerWidth;
      setPcScale(w > 0 && w < PC_BASE_WIDTH ? w / PC_BASE_WIDTH : 1);
    };
    updateScale();
    window.addEventListener('resize', updateScale);
    return () => window.removeEventListener('resize', updateScale);
  }, []);

  // 表示設定（テーマ & 文字サイズ & レイアウトモード）
  const { theme, fontSize, layoutMode, setTheme, setFontSize, setLayoutMode } = useAppearance();

  // メールビューア共通状態 & ハンドラー
  const {
    isLoggedIn,
    authChecked,
    currentUsername,
    servers,
    accounts,
    activeAccountId,
    isAddAccountOpen,
    setIsAddAccountOpen,
    setAddAccountServerId,
    addAccountUsername,
    setAddAccountUsername,
    addAccountPassword,
    setAddAccountPassword,
    addAccountLoading,
    addAccountError,
    handleSwitchAccount,
    handleRemoveAccount,
    handleAddAccount,
    usernameInput,
    setUsernameInput,
    passwordInput,
    setPasswordInput,
    loginLoading,
    loginError,
    folders,
    currentFolder,
    isSentOrDraft,
    currentPage,
    totalMessages,
    totalPages,
    hasPrevious,
    hasNext,
    startItem,
    endItem,
    emails,
    emailsLoading,
    emailsStreaming,
    emailsError,
    viewMode,
    setViewMode,
    selectedUid,
    detail,
    detailLoading,
    detailError,
    showRawHeaders,
    setShowRawHeaders,
    setBodyFormat,
    hasBothParts,
    currentFormat,
    authDomainInfo,
    authDomainLoading,
    shouldShowDomainAge,
    aiAnalysisEnabled,
    isAiAnalysisModalOpen,
    aiAnalysisLoading,
    aiAnalysisResult,
    aiAnalysisError,
    aiAnalysisSubject,
    aiPromptOpen,
    aiPromptLoading,
    aiPromptPreview,
    aiPromptError,
    toggleAiPromptPreview,
    runAiAnalysis,
    reanalyzeAiAnalysis,
    closeAiAnalysisModal,
    showSearchPanel,
    toggleSearchPanel,
    searchQueryInput,
    setSearchQueryInput,
    searchSinceInput,
    setSearchSinceInput,
    searchTargetInput,
    setSearchTargetInput,
    searchConditionInput,
    setSearchConditionInput,
    activeQuery,
    activeSince,
    activeTarget,
    activeOffset,
    activeCondition,
    checkedUids,
    isAllChecked,
    isPartiallyChecked,
    contextMenuPos,
    handleMailContextMenu,
    closeContextMenu,
    listScrollRef: mailListRef,
    handleListScroll,
    detailScrollRef: detailContentRef,
    handleFolderChange,
    resetToInitialView,
    handleLogin,
    handleOAuthLogin,
    oauthProviders,
    appLoggedIn,
    appUser,
    handleLogout,
    loadEmails,
    refreshEmails,
    handleSearchSubmit,
    handlePeriodPrev,
    handlePeriodNext,
    handleSearchClear,
    goToPage,
    backToList,
    toggleCheck,
    toggleFlagged,
    markCheckedAsSeen,
    handleDispatchEmails,
    handleMoveEmails,
    handleDeleteEmails,
    handleBatchDispatchAll,
    handleEmptyFolderAll,
    handleMarkFolderSeen,
    handleUploadEml,
    toast,
    showToast,
    setToast,
    confirmModalConfig,
    setConfirmModalConfig,
    batchModalConfig,
    setBatchModalConfig,
    handleSelectAll,
    handleCreateFolder,
    handleRenameFolder,
    handleDeleteFolder,
    newMailNotice,
    newMailFolders,
    dismissNewMailNotice,
    refreshFromNewMailNotice,
    navigateToFolderFromNotice,
    lastPolledAt,
    quota,
    backgroundStatus,
    desktopNotificationEnabled,
    toggleDesktopNotification,
    handleMailClick,
    handleListArrowKey,
  } = useMailViewer({
    appName: 'IMAPメール',
    isSinglePane: layoutMode === 'single',
  });

  const {
    isComposeOpen,
    composeInitialData,
    isCurrentFolderDraft,
    composeAuthFetch,
    openCompose,
    closeCompose,
    handleMailSent,
    handleDraftSaved,
  } = useComposeController({
    activeAccountId,
    currentUsername,
    currentFolder,
    currentPage,
    folders,
    loadEmails,
    setToast,
  });

  const [isSortRuleModalOpen, setIsSortRuleModalOpen] = useState(false);

  useEffect(() => {
    try {
      if (sessionStorage.getItem('mail_viewer_force_pc') === '1') {
        return;
      }
      const isMobileDevice =
        MOBILE_UA_REGEX.test(navigator.userAgent) ||
        (navigator.maxTouchPoints > 0 && window.innerWidth <= 768);
      if (isMobileDevice) {
        const targetUrl = isLoggedIn ? buildFolderUrl('/mobile/', currentFolder) : '/mobile/';
        window.location.replace(targetUrl);
      }
    } catch (e) {
      console.warn('mobile redirect check error:', e);
    }
  }, [isLoggedIn, currentFolder]);

  useEffect(() => {
    if (!isLoggedIn) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (
        e.key !== 'ArrowUp' &&
        e.key !== 'ArrowDown' &&
        e.key !== 'PageUp' &&
        e.key !== 'PageDown' &&
        e.key !== 'Home' &&
        e.key !== 'End'
      ) {
        return;
      }
      if (e.altKey || e.ctrlKey || e.metaKey) return;
      const active = document.activeElement as HTMLElement | null;
      if (active) {
        const tag = active.tagName;
        if (
          tag === 'INPUT' ||
          tag === 'TEXTAREA' ||
          tag === 'SELECT' ||
          tag === 'IFRAME' ||
          active.isContentEditable
        ) {
          return;
        }
      }
      e.preventDefault();
      if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
        handleListArrowKey(e.key === 'ArrowDown' ? 'down' : 'up', e.shiftKey, 1);
      } else if (e.key === 'PageDown' || e.key === 'PageUp') {
        handleListArrowKey(e.key === 'PageDown' ? 'down' : 'up', e.shiftKey, 10);
      } else if (e.key === 'Home' || e.key === 'End') {
        handleListArrowKey(e.key === 'End' ? 'down' : 'up', e.shiftKey, Number.MAX_SAFE_INTEGER);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isLoggedIn, handleListArrowKey]);

  // フォルダー作成・名前変更入力モーダル状態
  const [folderModalConfig, setFolderModalConfig] = useState<{
    isOpen: boolean;
    mode: 'create' | 'rename';
  }>({ isOpen: false, mode: 'create' });

  // フォルダー移動モーダル状態
  const [moveModalState, setMoveModalState] = useState<{
    isOpen: boolean;
    uids: number[];
    sourceFolder: string;
  } | null>(null);

  // 現在フォルダーのごみ箱判定
  const isTrash = isTrashFolder(currentFolder, folders.find((f) => f.fullName === currentFolder)?.role);

  // ペインの幅・高さ調整 (リサイザー)
  const {
    listPanelWidth,
    listPanelHeight,
    isResizing,
    containerRef,
    handleResizeStart,
    resetPaneSize,
  } = usePaneResizer(layoutMode);

  const isSingleDetailActive =
    layoutMode === 'single' &&
    viewMode === 'detail' &&
    Boolean(detail || detailLoading || detailError);
  const showListPane = layoutMode !== 'single' || !isSingleDetailActive;
  const showDetailPane = layoutMode !== 'single' || isSingleDetailActive;
  const showResizer = layoutMode === 'horizontal' || layoutMode === 'vertical';

  return (
    <div style={{ width: '100%', height: '100%', overflow: 'hidden' }}>
      <div
        className="pc-app-shell"
        style={
          pcScale < 1
            ? {
                width: '960px',
                height: `${100 / pcScale}dvh`,
                transform: `scale(${pcScale})`,
                transformOrigin: 'top left',
                display: 'flex',
                flexDirection: 'column',
                overflow: 'hidden',
              }
            : {
                width: '100%',
                height: '100%',
                display: 'flex',
                flexDirection: 'column',
                overflow: 'hidden',
              }
        }
      >
      {/* 1. トップバー */}
      <header className="app-header">
        <div className="header-left">
          <h1>
            <Link
              href="/?folder=INBOX"
              onClick={(e) => {
                if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) return;
                e.preventDefault();
                if (isLoggedIn) {
                  resetToInitialView();
                }
              }}
              style={{
                color: 'inherit',
                textDecoration: 'none',
                display: 'inline-flex',
                alignItems: 'center',
                gap: '8px',
              }}
              title="初期表示（INBOX）に戻る"
            >
              <AppLogoIcon size={24} />
              <span>IMAPメール</span>
            </Link>
          </h1>
        </div>
        <div className="header-right">
          {isLoggedIn && (
            <>
              <button
                type="button"
                className="btn compose-top-btn"
                onClick={() => openCompose('new')}
                title="新規メールを作成"
              >
                <ComposeIcon size={15} />
                <span>新規作成</span>
              </button>
              <button
                type="button"
                className="btn compose-top-btn"
                onClick={() => {
                  if (layoutMode === 'single' && viewMode === 'detail') {
                    setViewMode('list');
                  }
                  refreshEmails(false);
                }}
                disabled={emailsLoading || emailsStreaming}
                title="メール一覧・フォルダー通数を更新"
              >
                <RefreshIcon size={15} />
                <span>更新</span>
              </button>
            </>
          )}
          {/* アカウント・メニュー (右上) */}
          <HamburgerMenu
            variant="pc"
            isLoggedIn={isLoggedIn}
            currentFolder={currentFolder}
            viewMode={viewMode}
            accounts={accounts}
            activeAccountId={activeAccountId}
            theme={theme}
            fontSize={fontSize}
            layoutMode={layoutMode}
            setTheme={setTheme}
            setFontSize={setFontSize}
            onChangeLayoutMode={(mode) => {
              if (mode === 'single' && layoutMode !== 'single' && !detail) {
                setViewMode('list');
              }
              setLayoutMode(mode);
            }}
            onRefresh={(clearCache) => {
              if (layoutMode === 'single' && viewMode === 'detail') {
                setViewMode('list');
              }
              refreshEmails(clearCache);
            }}
            onSwitchAccount={handleSwitchAccount}
            onRemoveAccount={handleRemoveAccount}
            onOpenAddAccount={() => {
              setAddAccountServerId(servers[0]?.id || 'default');
              setAddAccountUsername('');
              setAddAccountPassword('');
              setIsAddAccountOpen(true);
            }}
            onOpenNetworkLog={() => setIsNetworkLogOpen(true)}
            desktopNotificationEnabled={desktopNotificationEnabled}
            onToggleDesktopNotification={toggleDesktopNotification}
            switchViewHref={isLoggedIn ? buildFolderUrl('/mobile/', currentFolder) : '/mobile/'}
            onSwitchView={() => {
              try {
                sessionStorage.removeItem('mail_viewer_force_pc');
              } catch {
                // ignore
              }
            }}
            onLogout={handleLogout}
          />
        </div>
      </header>

      {/* メインエリア */}
      <main className="app-main">
        {!authChecked ? (
          <div className="login-container">
            <div style={{ display: 'flex', alignItems: 'center', gap: '10px', color: 'var(--text-muted)', fontSize: '14px' }}>
              <span className="spinner-small" />
              <span>読み込み中...</span>
            </div>
          </div>
        ) : !isLoggedIn ? (
          /* ログイン画面 */
          <LoginScreen
            usernameInput={usernameInput}
            setUsernameInput={setUsernameInput}
            passwordInput={passwordInput}
            setPasswordInput={setPasswordInput}
            loginLoading={loginLoading}
            loginError={loginError}
            handleLogin={handleLogin}
            oauthProviders={oauthProviders}
            onOAuthLogin={handleOAuthLogin}
            appLoggedIn={appLoggedIn}
            appUser={appUser}
            onLogout={handleLogout}
          />
        ) : (
          /* メールビューア（左右ペイン / 上下ペイン / 1画面切替） */
          <section
            ref={containerRef}
            className={`mail-container layout-${layoutMode} ${isResizing ? 'resizing' : ''}`}
          >
            {/* 一覧エリア */}
            {showListPane && (
              <aside
                className="mail-list-panel"
                style={
                  layoutMode === 'horizontal'
                    ? { width: `${listPanelWidth}px` }
                    : layoutMode === 'vertical'
                    ? { height: `${listPanelHeight}px` }
                    : undefined
                }
              >
                {/* 2. 一覧ツールバー */}
                <div className="panel-header">
                  {/* 上段: フォルダー選択 & 検索トグルボタン */}
                  <div className="panel-header-row">
                    <FolderActionMenu
                      currentFolder={currentFolder}
                      folders={folders}
                      newMailFolders={newMailFolders}
                      onSelectFolder={handleFolderChange}
                      onOpenCreate={() => setFolderModalConfig({ isOpen: true, mode: 'create' })}
                      onOpenRename={() => setFolderModalConfig({ isOpen: true, mode: 'rename' })}
                      onDelete={handleDeleteFolder}
                      onDispatchAll={() => handleBatchDispatchAll()}
                      onEmptyFolder={() => handleEmptyFolderAll()}
                      onMarkAllSeen={(seen) => handleMarkFolderSeen(seen)}
                      onUploadEml={(file) => handleUploadEml(file)}
                      onOpenSortRules={() => setIsSortRuleModalOpen(true)}
                    />
                    <button
                      type="button"
                      className={`btn-search-toggle-pill ${showSearchPanel ? 'active' : ''} ${
                        activeQuery ? 'has-query' : ''
                      }`}
                      onClick={toggleSearchPanel}
                      title={
                        showSearchPanel
                          ? '検索パネルを閉じる'
                          : activeQuery
                          ? '検索パネルを開く（検索中）'
                          : '検索パネルを開く'
                      }
                      aria-label="検索"
                    >
                      <SearchIcon size={15} />
                      <span style={{ fontSize: '9px', marginLeft: '3px', opacity: 0.8 }}>
                        {showSearchPanel ? '▲' : '▼'}
                      </span>
                    </button>
                  </div>

                  {/* 検索パネル & 検索中バナー */}
                  <SearchPanel
                    idPrefix="pc"
                    showSearchPanel={showSearchPanel}
                    activeQuery={activeQuery}
                    activeSince={activeSince}
                    activeOffset={activeOffset}
                    activeCondition={activeCondition}
                    searchQueryInput={searchQueryInput}
                    searchSinceInput={searchSinceInput}
                    searchTargetInput={searchTargetInput}
                    searchConditionInput={searchConditionInput}
                    isSentOrDraft={isSentOrDraft}
                    emailsLoading={emailsLoading}
                    onSearchQueryChange={setSearchQueryInput}
                    onSearchSinceChange={setSearchSinceInput}
                    onSearchTargetChange={setSearchTargetInput}
                    onSearchConditionChange={setSearchConditionInput}
                    onSearchSubmit={handleSearchSubmit}
                    onSearchClear={handleSearchClear}
                    onPeriodPrev={handlePeriodPrev}
                    onPeriodNext={handlePeriodNext}
                  />

                  {/* 下段: 全選択チェックボックス & 操作メニュー & 件数表示 & 前後ページボタン */}
                  <MailListSubToolbar
                    isAllChecked={isAllChecked}
                    isPartiallyChecked={isPartiallyChecked}
                    checkedCount={checkedUids.size}
                    isSentOrDraft={isSentOrDraft}
                    isTrash={isTrash}
                    totalMessages={totalMessages}
                    startItem={startItem}
                    endItem={endItem}
                    currentPage={currentPage}
                    hasPrevious={hasPrevious}
                    hasNext={hasNext}
                    emailsLoading={emailsLoading}
                    emailsStreaming={emailsStreaming}
                    onSelectAll={handleSelectAll}
                    onDispatch={() => handleDispatchEmails()}
                    onOpenMove={() =>
                      setMoveModalState({
                        isOpen: true,
                        uids: Array.from(checkedUids),
                        sourceFolder: currentFolder,
                      })
                    }
                    onDelete={() => handleDeleteEmails()}
                    onGoToPage={goToPage}
                  />
                </div>

                {/* 4. メール一覧 */}
                <div
                  className="mail-list"
                  ref={mailListRef}
                  onScroll={handleListScroll}
                >
                  <MailListContent
                    emails={emails}
                    emailsLoading={emailsLoading}
                    emailsStreaming={emailsStreaming}
                    emailsError={emailsError}
                    activeQuery={activeQuery}
                    activeTarget={activeTarget}
                    checkedUids={checkedUids}
                    selectedUid={selectedUid}
                    isSentOrDraft={isSentOrDraft}
                    currentFolder={currentFolder}
                    currentPage={currentPage}
                    totalPages={totalPages}
                    totalMessages={totalMessages}
                    hasPrevious={hasPrevious}
                    hasNext={hasNext}
                    onMailClick={handleMailClick}
                    onMailContextMenu={handleMailContextMenu}
                    onToggleCheck={toggleCheck}
                    onToggleFlagged={toggleFlagged}
                    onGoToPage={goToPage}
                  />
                </div>
              </aside>
            )}

            {/* ペイン境界リサイザー（左右ペイン・上下ペイン時のみ表示） */}
            {showResizer && (
              <div
                className={`pane-resizer ${
                  layoutMode === 'vertical' ? 'resizer-vertical' : ''
                } ${isResizing ? 'dragging' : ''}`}
                onMouseDown={handleResizeStart}
                onDoubleClick={resetPaneSize}
                title={
                  layoutMode === 'vertical'
                    ? 'ドラッグして一覧と詳細の高さを調整（ダブルクリックで既定高さにリセット）'
                    : 'ドラッグして一覧と詳細の幅を調整（ダブルクリックで既定幅にリセット）'
                }
              />
            )}

            {/* 詳細エリア */}
            {showDetailPane && (
              <section className="mail-detail-panel">
                {/* 画面切替モード時の「一覧へ戻る」バー */}
                {layoutMode === 'single' && (
                  <div className="pc-single-back-bar">
                    <button
                      type="button"
                      className="btn-pc-back-to-list"
                      onClick={backToList}
                      title="メール一覧へ戻る"
                    >
                      &lt; 一覧へ戻る
                    </button>
                    {selectedUid !== null && (
                      <DetailActionBar
                        selectedUid={selectedUid}
                        detail={detail}
                        isSentOrDraft={isSentOrDraft}
                        isTrash={isTrash}
                        isCurrentFolderDraft={isCurrentFolderDraft}
                        currentFormat={currentFormat}
                        onDispatch={(uids) => handleDispatchEmails(uids)}
                        onOpenMove={(uid) =>
                          setMoveModalState({
                            isOpen: true,
                            uids: [uid],
                            sourceFolder: currentFolder,
                          })
                        }
                        onDelete={(uids) => handleDeleteEmails(uids)}
                        onToggleFlagged={(d) => void toggleFlagged(d.uid, d.folder || currentFolder)}
                        onCompose={openCompose}
                      />
                    )}
                  </div>
                )}

                {!detail && detailLoading ? (
                  <div className="empty-state">
                    <div className="detail-spinner" style={{ marginBottom: '12px' }} />
                    <p>メール詳細を読み込み中...</p>
                  </div>
                ) : !detail && detailError ? (
                  <div className="empty-state">
                    <p style={{ color: '#ef4444' }}>エラー: {detailError}</p>
                  </div>
                ) : !detail ? (
                  <div className="empty-state">
                    <p>
                      {layoutMode === 'vertical'
                        ? '表示するメールを上の一覧から選択してください'
                        : '表示するメールを左の一覧から選択してください'}
                    </p>
                  </div>
                ) : (
                  <div className="detail-content" ref={detailContentRef}>
                    {/* 6. 詳細ヘッダー */}
                    <div
                      className={`detail-header ${
                        isSentOrDraft
                          ? ''
                          : getAuthBgClass(detail.authResult?.dmarc?.status, detail.sentDate)
                      }`}
                    >
                      {/* 1. 題名 (Subject) */}
                      <div className="detail-subject-row">
                        <h2 className="detail-subject">{detail.subject || '(題名なし)'}</h2>
                        {layoutMode !== 'single' && (
                          <DetailActionMenu
                            detail={detail}
                            isCurrentFolderDraft={isCurrentFolderDraft}
                            isSentOrDraft={isSentOrDraft}
                            currentFormat={currentFormat}
                            onCompose={openCompose}
                          />
                        )}
                      </div>

                      {/* 2. 差出人ブロック (アイコン, From, ドメイン認証, ドメイン作成日 をひとまとめに) */}
                      <DetailSenderBox
                        detail={detail}
                        isSentOrDraft={isSentOrDraft}
                        shouldShowDomainAge={shouldShowDomainAge}
                        authDomainLoading={authDomainLoading}
                        authDomainInfo={authDomainInfo}
                        aiAnalysisEnabled={aiAnalysisEnabled}
                        aiAnalysisLoading={aiAnalysisLoading}
                        onAnalyzeWithAi={() => void runAiAnalysis(detail)}
                      />

                      {/* 2.5 宛先・返信先・日時エリア（差出人カードの外） */}
                      <DetailRecipientsBox
                        detail={detail}
                        isSentOrDraft={isSentOrDraft}
                        hasBothParts={hasBothParts}
                        currentFormat={currentFormat}
                        onChangeFormat={setBodyFormat}
                        showRawHeaders={showRawHeaders}
                        onToggleRawHeaders={() => setShowRawHeaders(!showRawHeaders)}
                      />

                      {/* 4. 展開される送信ドメイン認証詳細 & 全ヘッダーエリア */}
                      <RawHeadersPanel
                        detail={detail}
                        isSentOrDraft={isSentOrDraft}
                        shouldShowDomainAge={shouldShowDomainAge}
                        authDomainLoading={authDomainLoading}
                        authDomainInfo={authDomainInfo}
                        showRawHeaders={showRawHeaders}
                      />

                      <AttachmentList
                        uid={detail.uid}
                        folder={detail.folder}
                        attachments={detail.attachments}
                        variant="pc"
                      />
                    </div>

                    {/* 7. 本文エリア */}
                    <MailBodyArea
                      detail={detail}
                      detailLoading={detailLoading}
                      detailError={detailError}
                      currentFormat={currentFormat}
                      isSentOrDraft={isSentOrDraft}
                      theme={theme}
                      fontSize={fontSize}
                      scrollContainerRef={detailContentRef}
                      onOpenMailto={(data) => openCompose('new', null, data)}
                    />
                  </div>
                )}
              </section>
            )}
          </section>
        )}
      </main>

      {/* 最下部ステータスバー */}
      <AppStatusBar
        variant="pc"
        isLoggedIn={isLoggedIn}
        authChecked={authChecked}
        checkedCount={checkedUids.size}
        emailsStreaming={emailsStreaming}
        emailsLoading={emailsLoading}
        emailsCount={emails.length}
        detailLoading={detailLoading}
        backgroundStatus={backgroundStatus}
        emailsError={emailsError}
        lastPolledAt={lastPolledAt}
        currentUsername={currentUsername}
        quota={quota}
        folders={folders}
        onOpenNetworkLog={() => setIsNetworkLogOpen(true)}
      />

      {/* メール一覧右クリックメニュー */}
      <MailContextMenu
        position={contextMenuPos}
        checkedCount={checkedUids.size}
        onMarkSeen={(seen) => markCheckedAsSeen(seen, currentFolder)}
        onDelete={() => handleDeleteEmails()}
        onOpenMove={
          isSentOrDraft
            ? undefined
            : () =>
                setMoveModalState({
                  isOpen: true,
                  uids: Array.from(checkedUids),
                  sourceFolder: currentFolder,
                })
        }
        onDispatch={() => handleDispatchEmails()}
        canDispatch={!isSentOrDraft && !isTrash}
        isTrash={isTrash}
        onClose={closeContextMenu}
      />

      <MailViewerModals
        variant="pc"
        folders={folders}
        currentFolder={currentFolder}
        currentUsername={currentUsername}
        authFetch={composeAuthFetch}
        moveModalState={moveModalState}
        setMoveModalState={setMoveModalState}
        handleMoveEmails={handleMoveEmails}
        isSortRuleModalOpen={isSortRuleModalOpen}
        setIsSortRuleModalOpen={setIsSortRuleModalOpen}
        handleBatchDispatchAll={() => handleBatchDispatchAll()}
        toast={toast}
        setToast={setToast}
        confirmModalConfig={confirmModalConfig}
        setConfirmModalConfig={setConfirmModalConfig}
        batchModalConfig={batchModalConfig}
        setBatchModalConfig={setBatchModalConfig}
        folderModalConfig={folderModalConfig}
        setFolderModalConfig={setFolderModalConfig}
        handleCreateFolder={handleCreateFolder}
        handleRenameFolder={handleRenameFolder}
        newMailNotice={newMailNotice}
        refreshFromNewMailNotice={refreshFromNewMailNotice}
        navigateToFolderFromNotice={navigateToFolderFromNotice}
        dismissNewMailNotice={dismissNewMailNotice}
        isAddAccountOpen={isAddAccountOpen}
        setIsAddAccountOpen={setIsAddAccountOpen}
        addAccountUsername={addAccountUsername}
        setAddAccountUsername={setAddAccountUsername}
        addAccountPassword={addAccountPassword}
        setAddAccountPassword={setAddAccountPassword}
        addAccountLoading={addAccountLoading}
        addAccountError={addAccountError}
        handleAddAccount={handleAddAccount}
        oauthProviders={oauthProviders}
        handleOAuthLogin={handleOAuthLogin}
        isComposeOpen={isComposeOpen}
        composeInitialData={composeInitialData}
        closeCompose={closeCompose}
        handleMailSent={handleMailSent}
        handleDraftSaved={handleDraftSaved}
        isAiAnalysisModalOpen={isAiAnalysisModalOpen}
        onCloseAiAnalysisModal={closeAiAnalysisModal}
        onReanalyzeAiAnalysis={reanalyzeAiAnalysis}
        aiAnalysisLoading={aiAnalysisLoading}
        aiAnalysisResult={aiAnalysisResult}
        aiAnalysisError={aiAnalysisError}
        aiAnalysisSubject={aiAnalysisSubject}
        aiPromptOpen={aiPromptOpen}
        aiPromptLoading={aiPromptLoading}
        aiPromptPreview={aiPromptPreview}
        aiPromptError={aiPromptError}
        onToggleAiPromptPreview={() => void toggleAiPromptPreview()}
      />
      <NetworkLogModal
        isOpen={isNetworkLogOpen}
        onClose={() => setIsNetworkLogOpen(false)}
      />
      </div>
    </div>
  );
}
