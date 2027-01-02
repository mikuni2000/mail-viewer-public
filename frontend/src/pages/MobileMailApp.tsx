import React, { useEffect } from 'react';
import { buildFolderUrl } from '../types/mail';
import { useMailAppController } from '../hooks/useMailAppController';
import {
  useMobileSwipeAndPull,
  PULL_REFRESH_THRESHOLD,
} from '../hooks/useMobileSwipeAndPull';
import { MailAuthGate } from '../components/auth/MailAuthGate';
import { SearchPanel } from '../components/mail/SearchPanel';
import { MailListSubToolbar } from '../components/mail/MailListSubToolbar';
import { MailListContent } from '../components/mail/MailListContent';
import { NewMailBanner } from '../components/mail/NewMailBanner';
import { MailDetailView } from '../components/mail/MailDetailView';
import { BackToListButton } from '../components/mail/BackToListButton';
import { TriageBar } from '../components/mail/TriageBar';
import { MailViewerOverlays } from '../components/mail/MailViewerOverlays';
import { FolderActionMenu } from '../components/menu/FolderActionMenu';
import { DetailActionBar } from '../components/mail/DetailActionBar';
import { HamburgerMenu } from '../components/menu/HamburgerMenu';
import {
  AppLogoIcon,
  SearchIcon,
  ComposeIcon,
} from '../components/common/MailIcons';
import styles from './MobileMailApp.module.css';

export default function MobileMailApp() {
  const controller = useMailAppController({ isMobile: true });
  const { appearance, viewer, compose, isTrash } = controller;
  const { theme, fontSize, setTheme, setFontSize } = appearance;
  const {
    isLoggedIn,
    currentFolder,
    viewMode,
    selectedUid,
    emails,
    emailsLoading,
    emailsStreaming,
    currentPage,
    hasPrevious,
    hasNext,
    listScrollRef,
    selectEmail,
    backToList,
    goToPage,
    refreshEmails,
  } = viewer;

  // メール切替・画面遷移時にヘッダーボタン等のフォーカスを残さない
  useEffect(() => {
    if (document.activeElement instanceof HTMLElement) {
      document.activeElement.blur();
    }
  }, [viewMode, selectedUid]);

  const {
    mobileDetailViewRef,
    slideAnim,
    setSlideAnim,
    pullDistance,
    listSlideAnim,
    setListSlideAnim,
    applyDetailSwipeDrag,
    handleDetailSwipe,
    handleListTouchStart,
    handleListTouchMove,
    handleListTouchEnd,
    handleListTouchCancel,
    handleDetailTouchStart,
    handleDetailTouchMove,
    handleDetailTouchEnd,
    handleDetailTouchCancel,
  } = useMobileSwipeAndPull({
    viewMode,
    selectedUid,
    emails,
    emailsLoading,
    emailsStreaming,
    currentPage,
    hasPrevious,
    hasNext,
    listContainerRef: listScrollRef,
    onOpenEmailDetail: selectEmail,
    onGoToPage: goToPage,
    onRefreshEmails: refreshEmails,
  });

  return (
    <div className="mobile-app-wrapper">
      {/* 1. トップバー（モバイル仕様） */}
      <header className="mobile-header">
        <div className={`mobile-header-left ${styles.headerLeft}`}>
          {viewMode === 'detail' ? (
            <BackToListButton viewer={viewer} className="mobile-back-btn" />
          ) : (
            <>
              <a
                href="/mobile/?folder=INBOX"
                onClick={(e) => {
                  if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) return;
                  e.preventDefault();
                  if (isLoggedIn) {
                    viewer.handleFolderChange('INBOX');
                  }
                }}
                className={styles.brand}
                title="初期表示（INBOX）に戻る"
                aria-label="Mail Viewer"
              >
                <AppLogoIcon size={26} />
                {!isLoggedIn && (
                  <span className={styles.brandName}>
                    Mail Viewer
                  </span>
                )}
              </a>
              <div className={`mobile-app-brand ${styles.folderArea}`}>
                {isLoggedIn && (
                  <FolderActionMenu
                    isMobile
                    currentFolder={currentFolder}
                    folders={viewer.folders}
                    onSelectFolder={viewer.handleFolderChange}
                    onOpenCreate={controller.openCreateFolderModal}
                    onOpenRename={controller.openRenameFolderModal}
                    onDelete={viewer.handleDeleteFolder}
                    onDispatchAll={() => viewer.handleBatchDispatchAll()}
                    onEmptyFolder={() => viewer.handleEmptyFolderAll()}
                    onMarkAllSeen={(seen) => viewer.handleMarkFolderSeen(seen)}
                    onUploadEml={(file) => viewer.handleUploadEml(file)}
                  />
                )}
              </div>
            </>
          )}
        </div>

        {/* 右側: 検索アイコンボタン & ハンバーガーメニュー */}
        <div className="mobile-header-right">
          {isLoggedIn && viewMode !== 'detail' && (
            <>
              <button
                type="button"
                className={`btn-search-toggle-pill ${styles.searchButton} ${
                  viewer.showSearchPanel && viewMode === 'list' ? 'active' : ''
                } ${viewer.activeQuery ? 'has-query' : ''}`}
                onClick={viewer.toggleSearchPanel}
                title={
                  viewer.showSearchPanel && viewMode === 'list'
                    ? '検索パネルを閉じる'
                    : '検索パネルを開く'
                }
                aria-label="検索"
                aria-expanded={viewer.showSearchPanel && viewMode === 'list'}
              >
                <SearchIcon size={15} />
                {viewer.activeQuery && !(viewer.showSearchPanel && viewMode === 'list') && (
                  <span className="notice-dot" title="検索中" />
                )}
              </button>
              <button
                type="button"
                className="mobile-compose-header-btn"
                onClick={() => compose.openCompose('new')}
                title="新規メールを作成"
                aria-label="新規メールを作成"
              >
                <ComposeIcon size={15} />
              </button>
            </>
          )}
          {isLoggedIn && viewMode === 'detail' && selectedUid !== null && (viewer.isSentOrDraft || isTrash) && (
            <DetailActionBar
              selectedUid={selectedUid}
              detail={viewer.detail}
              isSentOrDraft={viewer.isSentOrDraft}
              isTrash={isTrash}
              isCurrentFolderDraft={compose.isCurrentFolderDraft}
              currentFormat={viewer.currentFormat}
              hasBothParts={viewer.hasBothParts}
              onChangeFormat={(fmt) => viewer.setBodyFormat(fmt)}
              onDispatch={(uids) => viewer.handleDispatchEmails(uids)}
              onOpenMove={(uid) => controller.openMoveModal([uid])}
              onDelete={(uids) => viewer.handleDeleteEmails(uids)}
              onToggleFlagged={(d) => void viewer.toggleFlagged(d.uid, d.folder || currentFolder)}
              onCompose={compose.openCompose}
              blurOnClick
              aiAnalysisEnabled={viewer.aiAnalysisEnabled}
              aiAnalysisLoading={viewer.aiAnalysisLoading}
              onAnalyzeWithAi={(d) => void viewer.runAiAnalysis(d)}
            />
          )}

          <HamburgerMenu
            variant="mobile"
            isLoggedIn={isLoggedIn}
            currentFolder={currentFolder}
            viewMode={viewMode}
            accounts={viewer.accounts}
            activeAccountId={viewer.activeAccountId}
            quota={viewer.quota}
            folders={viewer.folders}
            theme={theme}
            fontSize={fontSize}
            setTheme={setTheme}
            setFontSize={setFontSize}
            onRefresh={(clearCache) => {
              if (viewMode === 'detail') {
                backToList();
              }
              refreshEmails(clearCache);
            }}
            onSwitchAccount={viewer.handleSwitchAccount}
            onRemoveAccount={viewer.handleRemoveAccount}
            onOpenAddAccount={controller.openAddAccountModal}
            onOpenSortRules={() => controller.setIsSortRuleModalOpen(true)}
            onOpenNetworkLog={() => controller.setIsNetworkLogOpen(true)}
            switchViewHref={isLoggedIn ? buildFolderUrl('/', currentFolder) : '/'}
            onSwitchView={() => {
              try {
                sessionStorage.setItem('mail_viewer_force_pc', '1');
              } catch {
                // ignore
              }
            }}
            onLogout={viewer.handleLogout}
          />
        </div>
      </header>

      {/* メインエリア */}
      <main className="mobile-main">
        <MailAuthGate viewer={viewer}>
          {/* 画面1: 一覧エリア (スマホ専用 1画面レイアウト・スクロール位置保持) */}
          <div className={`mobile-list-view ${viewMode === 'list' ? '' : styles.hidden}`}>
            <SearchPanel
              idPrefix="m"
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
              isMobile
              isAllChecked={viewer.isAllChecked}
              isPartiallyChecked={viewer.isPartiallyChecked}
              checkedCount={viewer.checkedUids.size}
              isSentOrDraft={viewer.isSentOrDraft}
              isTrash={isTrash}
              totalMessages={viewer.totalMessages}
              startItem={viewer.startItem}
              endItem={viewer.endItem}
              currentPage={currentPage}
              hasPrevious={hasPrevious}
              hasNext={hasNext}
              emailsLoading={emailsLoading}
              emailsStreaming={emailsStreaming}
              onSelectAll={viewer.handleSelectAll}
              onDispatch={() => viewer.handleDispatchEmails()}
              onOpenMove={() => controller.openMoveModal(Array.from(viewer.checkedUids))}
              onDelete={() => viewer.handleDeleteEmails()}
              onGoToPage={goToPage}
            />

            <NewMailBanner
              notice={viewer.newMailNotice}
              onShow={viewer.showNewMail}
              onDismiss={viewer.dismissNewMailNotice}
            />

            <div
              className={`mobile-mail-items${listSlideAnim === 'prev' ? ' mobile-slide-in-prev' : listSlideAnim === 'next' ? ' mobile-slide-in-next' : ''}`}
              ref={listScrollRef}
              onAnimationEnd={(e) => {
                if (e.target === e.currentTarget) {
                  setListSlideAnim(null);
                }
              }}
              onScroll={viewer.handleListScroll}
              onTouchStart={handleListTouchStart}
              onTouchMove={handleListTouchMove}
              onTouchEnd={handleListTouchEnd}
              onTouchCancel={handleListTouchCancel}
            >
              {pullDistance > 0 && (
                <div
                  className="mobile-pull-indicator"
                  style={{
                    height: `${pullDistance}px`,
                    opacity: Math.min(1, pullDistance / PULL_REFRESH_THRESHOLD),
                  }}
                >
                  <span>
                    {pullDistance >= PULL_REFRESH_THRESHOLD ? '↻ 離して更新' : '↓ 引っ張って更新'}
                  </span>
                </div>
              )}
              <MailListContent
                isMobile
                emails={emails}
                emailsLoading={emailsLoading}
                emailsStreaming={emailsStreaming}
                emailsError={viewer.emailsError}
                activeQuery={viewer.activeQuery}
                activeTarget={viewer.activeTarget}
                checkedUids={viewer.checkedUids}
                isSentOrDraft={viewer.isSentOrDraft}
                currentFolder={currentFolder}
                currentPage={currentPage}
                totalPages={viewer.totalPages}
                totalMessages={viewer.totalMessages}
                hasPrevious={hasPrevious}
                hasNext={hasNext}
                onMailClick={(uid) => selectEmail(uid)}
                onMailContextMenu={viewer.handleMailContextMenu}
                onToggleCheck={viewer.toggleCheck}
                onToggleFlagged={viewer.toggleFlagged}
                onGoToPage={goToPage}
              />
            </div>
          </div>

          {/* 画面2: 詳細エリア (スマホ専用 全画面表示) */}
          {viewMode === 'detail' && (
            <div
              key={selectedUid ?? 'detail'}
              ref={mobileDetailViewRef}
              className={`mobile-detail-view${slideAnim === 'prev' ? ' mobile-slide-in-prev' : slideAnim === 'next' ? ' mobile-slide-in-next' : ''}`}
              onAnimationEnd={(e) => {
                if (e.target === e.currentTarget) {
                  setSlideAnim(null);
                }
              }}
              onTouchStart={handleDetailTouchStart}
              onTouchMove={handleDetailTouchMove}
              onTouchEnd={handleDetailTouchEnd}
              onTouchCancel={handleDetailTouchCancel}
            >
              <MailDetailView
                variant="mobile"
                controller={controller}
                onHorizontalSwipe={handleDetailSwipe}
                onHorizontalSwipeDrag={applyDetailSwipeDrag}
              />
            </div>
          )}
          {viewMode === 'detail' && (
            <TriageBar controller={controller} onAdvance={() => setSlideAnim('next')} />
          )}
        </MailAuthGate>
      </main>

      <MailViewerOverlays variant="mobile" controller={controller} />
    </div>
  );
}
