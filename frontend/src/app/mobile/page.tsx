'use client';

import React, { useState, useEffect } from 'react';
import Link from 'next/link';
import {
  getAuthBgClass,
  buildFolderUrl,
  isTrashFolder,
} from '../../types/mail';
import { useAppearance } from '../../hooks/useAppearance';
import { useMailViewer } from '../../hooks/useMailViewer';
import {
  useMobileSwipeAndPull,
  PULL_REFRESH_THRESHOLD,
} from '../../hooks/useMobileSwipeAndPull';
import { SearchPanel } from '../../components/mail/SearchPanel';
import { DetailRecipientsBox } from '../../components/mail/DetailRecipientsBox';
import { DetailSenderBox } from '../../components/mail/DetailSenderBox';
import { MailListSubToolbar } from '../../components/mail/MailListSubToolbar';
import { MailListContent } from '../../components/mail/MailListContent';
import { AppStatusBar } from '../../components/mail/AppStatusBar';
import { RawHeadersPanel } from '../../components/mail/RawHeadersSection';
import { MailBodyArea } from '../../components/mail/MailBodyArea';
import { MailContextMenu } from '../../components/menu/ActionMenu';
import { FolderActionMenu } from '../../components/menu/FolderActionMenu';
import { AttachmentList } from '../../components/mail/AttachmentList';
import { MailViewerModals } from '../../components/modals/MailViewerModals';
import { NetworkLogModal } from '../../components/modals/NetworkLogModal';
import { DetailActionBar } from '../../components/mail/DetailActionBar';
import { useComposeController } from '../../hooks/useComposeController';
import { HamburgerMenu } from '../../components/menu/HamburgerMenu';
import { LoginScreen } from '../../components/auth/LoginScreen';
import {
  AppLogoIcon,
  SearchIcon,
  ComposeIcon,
} from '../../components/common/MailIcons';

export default function MobileMailApp() {
  const [isNetworkLogOpen, setIsNetworkLogOpen] = useState<boolean>(false);
  // 表示設定（テーマ & 文字サイズ）
  const { theme, fontSize, setTheme, setFontSize } = useAppearance();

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
    listScrollRef: listContainerRef,
    handleListScroll,
    detailScrollRef: mobileDetailBodyRef,
    handleFolderChange,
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
    selectEmail: openEmailDetail,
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
    lastPolledAt,
    quota,
    backgroundStatus,
    newMailNotice,
    newMailFolders,
    refreshFromNewMailNotice,
    navigateToFolderFromNotice,
    dismissNewMailNotice,
  } = useMailViewer({ appName: 'IMAPメール', isMobile: true });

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

  const [isSortRuleModalOpen, setIsSortRuleModalOpen] = useState(false);

  // 現在フォルダーのごみ箱判定
  const isTrash = isTrashFolder(currentFolder, folders.find((f) => f.fullName === currentFolder)?.role);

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
    listContainerRef,
    onOpenEmailDetail: openEmailDetail,
    onGoToPage: goToPage,
    onRefreshEmails: refreshEmails,
  });

  return (
    <div className="mobile-app-wrapper">
      {/* 1. トップバー（モバイル仕様） */}
      <header className="mobile-header">
        <div className="mobile-header-left" style={{ flex: 1, minWidth: 0, display: 'flex', alignItems: 'center', gap: '8px' }}>
          {viewMode === 'detail' ? (
            <button className="mobile-back-btn" onClick={backToList} title="一覧へ戻る">
              &lt; 一覧へ戻る
            </button>
          ) : (
            <>
              <Link
                href="/mobile/?folder=INBOX"
                onClick={(e) => {
                  if (e.metaKey || e.ctrlKey || e.shiftKey || e.altKey || e.button !== 0) return;
                  e.preventDefault();
                  if (isLoggedIn) {
                    handleFolderChange('INBOX');
                  }
                }}
                style={{
                  display: 'inline-flex',
                  alignItems: 'center',
                  gap: '7px',
                  flexShrink: 0,
                  textDecoration: 'none',
                  color: 'var(--text-primary)',
                }}
                title="初期表示（INBOX）に戻る"
                aria-label="IMAPメール"
              >
                <AppLogoIcon size={26} />
                {!isLoggedIn && (
                  <span style={{ fontSize: '1.05rem', fontWeight: 700, whiteSpace: 'nowrap' }}>
                    IMAPメール
                  </span>
                )}
              </Link>
              <div className="mobile-app-brand" style={{ flex: 1, minWidth: 0 }}>
                {isLoggedIn && (
                  <FolderActionMenu
                    isMobile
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
                className={`btn-search-toggle-pill ${
                  showSearchPanel && viewMode === 'list' ? 'active' : ''
                } ${activeQuery ? 'has-query' : ''}`}
                onClick={toggleSearchPanel}
                title={showSearchPanel && viewMode === 'list' ? '検索パネルを閉じる' : '検索パネルを開く'}
                aria-label="検索"
                style={{ position: 'relative' }}
              >
                <SearchIcon size={15} />
                <span style={{ fontSize: '9px', marginLeft: '3px', opacity: 0.8 }}>
                  {showSearchPanel && viewMode === 'list' ? '▲' : '▼'}
                </span>
                {activeQuery && !(showSearchPanel && viewMode === 'list') && (
                  <span className="mobile-hamburger-badge" title="検索中" />
                )}
              </button>
              <button
                type="button"
                className="mobile-compose-header-btn"
                onClick={() => openCompose('new')}
                title="新規メールを作成"
                aria-label="新規メールを作成"
              >
                <ComposeIcon size={15} />
              </button>
            </>
          )}
          {isLoggedIn && viewMode === 'detail' && selectedUid !== null && (
            <DetailActionBar
              selectedUid={selectedUid}
              detail={detail}
              isSentOrDraft={isSentOrDraft}
              isTrash={isTrash}
              isCurrentFolderDraft={isCurrentFolderDraft}
              currentFormat={currentFormat}
              hasBothParts={hasBothParts}
              onChangeFormat={(fmt) => setBodyFormat(fmt)}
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
              blurOnClick
            />
          )}

          {/* アカウント・メニュー (右上) */}
          <HamburgerMenu
            variant="mobile"
            isLoggedIn={isLoggedIn}
            currentFolder={currentFolder}
            viewMode={viewMode}
            accounts={accounts}
            activeAccountId={activeAccountId}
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
            onSwitchAccount={handleSwitchAccount}
            onRemoveAccount={handleRemoveAccount}
            onOpenAddAccount={() => {
              setAddAccountServerId(servers[0]?.id || 'default');
              setAddAccountUsername('');
              setAddAccountPassword('');
              setIsAddAccountOpen(true);
            }}
            onOpenNetworkLog={() => setIsNetworkLogOpen(true)}
            switchViewHref={isLoggedIn ? buildFolderUrl('/', currentFolder) : '/'}
            onSwitchView={() => {
              try {
                sessionStorage.setItem('mail_viewer_force_pc', '1');
              } catch {
                // ignore
              }
            }}
            onLogout={handleLogout}
          />
        </div>
      </header>

      {/* メインエリア */}
      <main className="mobile-main">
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
          <>
            {/* ========================================================
               画面1: 一覧エリア (スマホ専用 1画面レイアウト・スクロール位置保持)
               ======================================================== */}
            <div
              className="mobile-list-view"
              style={{ display: viewMode === 'list' ? 'flex' : 'none' }}
            >
              {/* 2. 検索パネル & 検索中バナー (固定・スクロール対象外) */}
              <SearchPanel
                idPrefix="m"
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

              {/* 3. 一覧ツールバー */}
              <MailListSubToolbar
                isMobile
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

              {/* 4. メール一覧 (スクロール領域) */}
              <div
                className={`mobile-mail-items${listSlideAnim === 'prev' ? ' mobile-slide-in-prev' : listSlideAnim === 'next' ? ' mobile-slide-in-next' : ''}`}
                ref={listContainerRef}
                onAnimationEnd={(e) => {
                  if (e.target === e.currentTarget) {
                    setListSlideAnim(null);
                  }
                }}
                onScroll={handleListScroll}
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
                    <span>{pullDistance >= PULL_REFRESH_THRESHOLD ? '↻ 離して更新' : '↓ 引っ張って更新'}</span>
                  </div>
                )}
                <MailListContent
                  isMobile
                  emails={emails}
                  emailsLoading={emailsLoading}
                  emailsStreaming={emailsStreaming}
                  emailsError={emailsError}
                  activeQuery={activeQuery}
                  activeTarget={activeTarget}
                  checkedUids={checkedUids}
                  isSentOrDraft={isSentOrDraft}
                  currentFolder={currentFolder}
                  currentPage={currentPage}
                  totalPages={totalPages}
                  totalMessages={totalMessages}
                  hasPrevious={hasPrevious}
                  hasNext={hasNext}
                  onMailClick={(uid) => openEmailDetail(uid)}
                  onMailContextMenu={handleMailContextMenu}
                  onToggleCheck={toggleCheck}
                  onToggleFlagged={toggleFlagged}
                  onGoToPage={goToPage}
                />
              </div>
            </div>

            {/* ========================================================
               画面2: 詳細エリア (スマホ専用 全画面表示)
               ======================================================== */}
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
                {!detail && detailLoading ? (
                  <div
                    style={{
                      padding: '60px 16px',
                      textAlign: 'center',
                      color: 'var(--text-muted)',
                    }}
                  >
                    <div className="detail-spinner" style={{ margin: '0 auto 12px auto' }} />
                    メール本文を読み込み中...
                  </div>
                ) : !detail && detailError ? (
                  <div style={{ padding: '24px 16px', color: '#ef4444' }}>
                    エラー: {detailError}
                    <div style={{ marginTop: '16px' }}>
                      <button className="btn btn-outline" onClick={backToList}>
                        一覧へ戻る
                      </button>
                    </div>
                  </div>
                ) : !detail ? null : (
                  <div className="mobile-detail-body-wrapper" ref={mobileDetailBodyRef}>
                    {/* 6. 詳細ヘッダー */}
                    <div
                      className={`mobile-detail-header-card ${
                        isSentOrDraft
                          ? ''
                          : getAuthBgClass(detail.authResult?.dmarc?.status, detail.sentDate)
                      }`}
                    >
                      {/* 1. 題名 (Subject) */}
                      <div className="mobile-detail-title-row">
                        <h1 className="mobile-detail-title">{detail.subject || '(題名なし)'}</h1>
                      </div>

                      {/* 2. 差出人ブロック (アイコン, From, ドメイン認証, ドメイン作成日 をひとまとめに) */}
                      <DetailSenderBox
                        detail={detail}
                        isSentOrDraft={isSentOrDraft}
                        shouldShowDomainAge={shouldShowDomainAge}
                        authDomainLoading={authDomainLoading}
                        authDomainInfo={authDomainInfo}
                        isMobile
                        aiAnalysisEnabled={aiAnalysisEnabled}
                        aiAnalysisLoading={aiAnalysisLoading}
                        onAnalyzeWithAi={() => void runAiAnalysis(detail)}
                      />

                      {/* 2.5 Cc・Bcc・日時エリア（差出人カードの外、返信先・宛先は詳細内に移動） */}
                      <DetailRecipientsBox
                        detail={detail}
                        isSentOrDraft={isSentOrDraft}
                        hasBothParts={false}
                        currentFormat={currentFormat}
                        onChangeFormat={setBodyFormat}
                        showRawHeaders={showRawHeaders}
                        onToggleRawHeaders={() => setShowRawHeaders(!showRawHeaders)}
                        isMobile
                      />

                      {/* 4. 展開される送信ドメイン認証詳細 & 全ヘッダーエリア */}
                      <RawHeadersPanel
                        detail={detail}
                        isSentOrDraft={isSentOrDraft}
                        shouldShowDomainAge={shouldShowDomainAge}
                        authDomainLoading={authDomainLoading}
                        authDomainInfo={authDomainInfo}
                        showRawHeaders={showRawHeaders}
                        isMobile
                      />

                      {/* 添付ファイル */}
                      <AttachmentList
                        uid={detail.uid}
                        folder={detail.folder}
                        attachments={detail.attachments}
                        variant="mobile"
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
                      isMobile
                      scrollContainerRef={mobileDetailBodyRef}
                      onHorizontalSwipe={handleDetailSwipe}
                      onHorizontalSwipeDrag={applyDetailSwipeDrag}
                      onOpenMailto={(data) => openCompose('new', null, data)}
                    />
                  </div>
                )}
              </div>
            )}
          </>
        )}
      </main>

      {/* 最下部ステータスバー */}
      <AppStatusBar
        variant="mobile"
        isLoggedIn={isLoggedIn}
        authChecked={authChecked}
        viewMode={viewMode}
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
        variant="mobile"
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
  );
}
