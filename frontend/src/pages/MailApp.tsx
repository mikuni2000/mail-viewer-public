import React, { useState, useEffect } from 'react';
import { buildFolderUrl } from '../types/mail';
import { useMailAppController } from '../hooks/useMailAppController';
import { usePaneResizer } from '../hooks/usePaneResizer';
import { MailAuthGate } from '../components/auth/MailAuthGate';
import { SearchPanel } from '../components/mail/SearchPanel';
import { MailListSubToolbar } from '../components/mail/MailListSubToolbar';
import { MailListContent } from '../components/mail/MailListContent';
import { MailDetailView } from '../components/mail/MailDetailView';
import { MailViewerOverlays } from '../components/mail/MailViewerOverlays';
import { FolderActionMenu } from '../components/menu/FolderActionMenu';
import { DetailActionBar } from '../components/mail/DetailActionBar';
import { HamburgerMenu } from '../components/menu/HamburgerMenu';
import {
  AppLogoIcon,
  SearchIcon,
  ComposeIcon,
  RefreshIcon,
} from '../components/common/MailIcons';

const MOBILE_UA_REGEX = /Android|iPhone|iPod|BlackBerry|IEMobile|Opera Mini/i;

export default function MailApp() {
  const [pcScale, setPcScale] = useState<number>(1);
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

  const controller = useMailAppController({ isMobile: false });
  const { appearance, viewer, compose, isTrash } = controller;
  const { theme, fontSize, layoutMode, setTheme, setFontSize, setLayoutMode } = appearance;
  const {
    isLoggedIn,
    currentFolder,
    viewMode,
    setViewMode,
    detail,
    detailLoading,
    detailError,
    emailsLoading,
    emailsStreaming,
    handleListArrowKey,
  } = viewer;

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
              <a
                href="/?folder=INBOX"
                onClick={(e) => {
                  if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) return;
                  e.preventDefault();
                  if (isLoggedIn) {
                    viewer.resetToInitialView();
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
              </a>
            </h1>
          </div>
          <div className="header-right">
            {isLoggedIn && (
              <>
                <button
                  type="button"
                  className="btn compose-top-btn"
                  onClick={() => compose.openCompose('new')}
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
                    viewer.refreshEmails(false);
                  }}
                  disabled={emailsLoading || emailsStreaming}
                  title="メール一覧・フォルダー通数を更新"
                >
                  <RefreshIcon size={15} />
                  <span>更新</span>
                </button>
              </>
            )}
            <HamburgerMenu
              variant="pc"
              isLoggedIn={isLoggedIn}
              currentFolder={currentFolder}
              viewMode={viewMode}
              accounts={viewer.accounts}
              activeAccountId={viewer.activeAccountId}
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
                viewer.refreshEmails(clearCache);
              }}
              onSwitchAccount={viewer.handleSwitchAccount}
              onRemoveAccount={viewer.handleRemoveAccount}
              onOpenAddAccount={controller.openAddAccountModal}
              onOpenNetworkLog={() => controller.setIsNetworkLogOpen(true)}
              desktopNotificationEnabled={viewer.desktopNotificationEnabled}
              onToggleDesktopNotification={viewer.toggleDesktopNotification}
              switchViewHref={isLoggedIn ? buildFolderUrl('/mobile/', currentFolder) : '/mobile/'}
              onSwitchView={() => {
                try {
                  sessionStorage.removeItem('mail_viewer_force_pc');
                } catch {
                  // ignore
                }
              }}
              onLogout={viewer.handleLogout}
            />
          </div>
        </header>

        {/* メインエリア */}
        <main className="app-main">
          <MailAuthGate viewer={viewer}>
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
                  <div className="panel-header">
                    <div className="panel-header-row">
                      <FolderActionMenu
                        currentFolder={currentFolder}
                        folders={viewer.folders}
                        newMailFolders={viewer.newMailFolders}
                        onSelectFolder={viewer.handleFolderChange}
                        onOpenCreate={controller.openCreateFolderModal}
                        onOpenRename={controller.openRenameFolderModal}
                        onDelete={viewer.handleDeleteFolder}
                        onDispatchAll={() => viewer.handleBatchDispatchAll()}
                        onEmptyFolder={() => viewer.handleEmptyFolderAll()}
                        onMarkAllSeen={(seen) => viewer.handleMarkFolderSeen(seen)}
                        onUploadEml={(file) => viewer.handleUploadEml(file)}
                        onOpenSortRules={() => controller.setIsSortRuleModalOpen(true)}
                      />
                      <button
                        type="button"
                        className={`btn-search-toggle-pill ${viewer.showSearchPanel ? 'active' : ''} ${
                          viewer.activeQuery ? 'has-query' : ''
                        }`}
                        onClick={viewer.toggleSearchPanel}
                        title={
                          viewer.showSearchPanel
                            ? '検索パネルを閉じる'
                            : viewer.activeQuery
                              ? '検索パネルを開く（検索中）'
                              : '検索パネルを開く'
                        }
                        aria-label="検索"
                      >
                        <SearchIcon size={15} />
                        <span style={{ fontSize: '9px', marginLeft: '3px', opacity: 0.8 }}>
                          {viewer.showSearchPanel ? '▲' : '▼'}
                        </span>
                      </button>
                    </div>

                    <SearchPanel
                      idPrefix="pc"
                      showSearchPanel={viewer.showSearchPanel}
                      activeQuery={viewer.activeQuery}
                      activeSince={viewer.activeSince}
                      activeOffset={viewer.activeOffset}
                      activeCondition={viewer.activeCondition}
                      searchQueryInput={viewer.searchQueryInput}
                      searchSinceInput={viewer.searchSinceInput}
                      searchTargetInput={viewer.searchTargetInput}
                      searchConditionInput={viewer.searchConditionInput}
                      isSentOrDraft={viewer.isSentOrDraft}
                      emailsLoading={emailsLoading}
                      onSearchQueryChange={viewer.setSearchQueryInput}
                      onSearchSinceChange={viewer.setSearchSinceInput}
                      onSearchTargetChange={viewer.setSearchTargetInput}
                      onSearchConditionChange={viewer.setSearchConditionInput}
                      onSearchSubmit={viewer.handleSearchSubmit}
                      onSearchClear={viewer.handleSearchClear}
                      onPeriodPrev={viewer.handlePeriodPrev}
                      onPeriodNext={viewer.handlePeriodNext}
                    />

                    <MailListSubToolbar
                      isAllChecked={viewer.isAllChecked}
                      isPartiallyChecked={viewer.isPartiallyChecked}
                      checkedCount={viewer.checkedUids.size}
                      isSentOrDraft={viewer.isSentOrDraft}
                      isTrash={isTrash}
                      totalMessages={viewer.totalMessages}
                      startItem={viewer.startItem}
                      endItem={viewer.endItem}
                      currentPage={viewer.currentPage}
                      hasPrevious={viewer.hasPrevious}
                      hasNext={viewer.hasNext}
                      emailsLoading={emailsLoading}
                      emailsStreaming={emailsStreaming}
                      onSelectAll={viewer.handleSelectAll}
                      onDispatch={() => viewer.handleDispatchEmails()}
                      onOpenMove={() => controller.openMoveModal(Array.from(viewer.checkedUids))}
                      onDelete={() => viewer.handleDeleteEmails()}
                      onGoToPage={viewer.goToPage}
                    />
                  </div>

                  <div
                    className="mail-list"
                    ref={viewer.listScrollRef}
                    onScroll={viewer.handleListScroll}
                  >
                    <MailListContent
                      emails={viewer.emails}
                      emailsLoading={emailsLoading}
                      emailsStreaming={emailsStreaming}
                      emailsError={viewer.emailsError}
                      activeQuery={viewer.activeQuery}
                      activeTarget={viewer.activeTarget}
                      checkedUids={viewer.checkedUids}
                      selectedUid={viewer.selectedUid}
                      isSentOrDraft={viewer.isSentOrDraft}
                      currentFolder={currentFolder}
                      currentPage={viewer.currentPage}
                      totalPages={viewer.totalPages}
                      totalMessages={viewer.totalMessages}
                      hasPrevious={viewer.hasPrevious}
                      hasNext={viewer.hasNext}
                      onMailClick={viewer.handleMailClick}
                      onMailContextMenu={viewer.handleMailContextMenu}
                      onToggleCheck={viewer.toggleCheck}
                      onToggleFlagged={viewer.toggleFlagged}
                      onGoToPage={viewer.goToPage}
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
                  {layoutMode === 'single' && (
                    <div className="pc-single-back-bar">
                      <button
                        type="button"
                        className="btn-pc-back-to-list"
                        onClick={viewer.backToList}
                        title="メール一覧へ戻る"
                      >
                        &lt; 一覧へ戻る
                      </button>
                      {viewer.selectedUid !== null && (
                        <DetailActionBar
                          selectedUid={viewer.selectedUid}
                          detail={detail}
                          isSentOrDraft={viewer.isSentOrDraft}
                          isTrash={isTrash}
                          isCurrentFolderDraft={compose.isCurrentFolderDraft}
                          currentFormat={viewer.currentFormat}
                          onDispatch={(uids) => viewer.handleDispatchEmails(uids)}
                          onOpenMove={(uid) => controller.openMoveModal([uid])}
                          onDelete={(uids) => viewer.handleDeleteEmails(uids)}
                          onToggleFlagged={(d) =>
                            void viewer.toggleFlagged(d.uid, d.folder || currentFolder)
                          }
                          onCompose={compose.openCompose}
                        />
                      )}
                    </div>
                  )}

                  <MailDetailView variant="pc" controller={controller} />
                </section>
              )}
            </section>
          </MailAuthGate>
        </main>

        <MailViewerOverlays variant="pc" controller={controller} />
      </div>
    </div>
  );
}
