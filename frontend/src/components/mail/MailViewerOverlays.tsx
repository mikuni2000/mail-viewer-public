import React from 'react';
import type { MailAppController } from '../../hooks/useMailAppController';
import { AppStatusBar } from './AppStatusBar';
import { MailContextMenu } from '../menu/ActionMenu';
import { MailViewerModals } from '../modals/MailViewerModals';
import { NetworkLogModal } from '../modals/NetworkLogModal';

export interface MailViewerOverlaysProps {
  variant: 'pc' | 'mobile';
  controller: MailAppController;
}

/**
 * PC版・モバイル版で共通のステータスバー・右クリックメニュー・各種モーダル群。
 */
export function MailViewerOverlays({ variant, controller }: MailViewerOverlaysProps) {
  const {
    viewer,
    compose,
    isTrash,
    isNetworkLogOpen,
    setIsNetworkLogOpen,
    isSortRuleModalOpen,
    setIsSortRuleModalOpen,
    folderModalConfig,
    setFolderModalConfig,
    moveModalState,
    setMoveModalState,
    openMoveModal,
  } = controller;

  return (
    <>
      <AppStatusBar
        variant={variant}
        isLoggedIn={viewer.isLoggedIn}
        authChecked={viewer.authChecked}
        viewMode={variant === 'mobile' ? viewer.viewMode : undefined}
        checkedCount={viewer.checkedUids.size}
        emailsStreaming={viewer.emailsStreaming}
        emailsLoading={viewer.emailsLoading}
        emailsCount={viewer.emails.length}
        detailLoading={viewer.detailLoading}
        backgroundStatus={viewer.backgroundStatus}
        emailsError={viewer.emailsError}
        lastPolledAt={viewer.lastPolledAt}
        currentUsername={viewer.currentUsername}
        quota={viewer.quota}
        folders={viewer.folders}
        onOpenNetworkLog={() => setIsNetworkLogOpen(true)}
      />

      <MailContextMenu
        position={viewer.contextMenuPos}
        checkedCount={viewer.checkedUids.size}
        onMarkSeen={(seen) => viewer.markCheckedAsSeen(seen, viewer.currentFolder)}
        onDelete={() => viewer.handleDeleteEmails()}
        onOpenMove={
          viewer.isSentOrDraft
            ? undefined
            : () => openMoveModal(Array.from(viewer.checkedUids))
        }
        onDispatch={() => viewer.handleDispatchEmails()}
        canDispatch={!viewer.isSentOrDraft && !isTrash}
        isTrash={isTrash}
        onClose={viewer.closeContextMenu}
      />

      <MailViewerModals
        variant={variant}
        folders={viewer.folders}
        currentFolder={viewer.currentFolder}
        currentUsername={viewer.currentUsername}
        moveModalState={moveModalState}
        setMoveModalState={setMoveModalState}
        handleMoveEmails={viewer.handleMoveEmails}
        isSortRuleModalOpen={isSortRuleModalOpen}
        setIsSortRuleModalOpen={setIsSortRuleModalOpen}
        handleBatchDispatchAll={() => viewer.handleBatchDispatchAll()}
        toast={viewer.toast}
        setToast={viewer.setToast}
        confirmModalConfig={viewer.confirmModalConfig}
        setConfirmModalConfig={viewer.setConfirmModalConfig}
        batchModalConfig={viewer.batchModalConfig}
        setBatchModalConfig={viewer.setBatchModalConfig}
        folderModalConfig={folderModalConfig}
        setFolderModalConfig={setFolderModalConfig}
        handleCreateFolder={viewer.handleCreateFolder}
        handleRenameFolder={viewer.handleRenameFolder}
        newMailNotice={viewer.newMailNotice}
        refreshFromNewMailNotice={viewer.refreshFromNewMailNotice}
        navigateToFolderFromNotice={viewer.navigateToFolderFromNotice}
        dismissNewMailNotice={viewer.dismissNewMailNotice}
        isAddAccountOpen={viewer.isAddAccountOpen}
        setIsAddAccountOpen={viewer.setIsAddAccountOpen}
        addAccountUsername={viewer.addAccountUsername}
        setAddAccountUsername={viewer.setAddAccountUsername}
        addAccountPassword={viewer.addAccountPassword}
        setAddAccountPassword={viewer.setAddAccountPassword}
        addAccountLoading={viewer.addAccountLoading}
        addAccountError={viewer.addAccountError}
        handleAddAccount={viewer.handleAddAccount}
        oauthProviders={viewer.oauthProviders}
        handleOAuthLogin={viewer.handleOAuthLogin}
        isComposeOpen={compose.isComposeOpen}
        composeInitialData={compose.composeInitialData}
        closeCompose={compose.closeCompose}
        handleMailSent={compose.handleMailSent}
        handleDraftSaved={compose.handleDraftSaved}
        isAiAnalysisModalOpen={viewer.isAiAnalysisModalOpen}
        onCloseAiAnalysisModal={viewer.closeAiAnalysisModal}
        onReanalyzeAiAnalysis={viewer.reanalyzeAiAnalysis}
        aiAnalysisLoading={viewer.aiAnalysisLoading}
        aiAnalysisResult={viewer.aiAnalysisResult}
        aiAnalysisError={viewer.aiAnalysisError}
        aiAnalysisSubject={viewer.aiAnalysisSubject}
        aiPromptOpen={viewer.aiPromptOpen}
        aiPromptLoading={viewer.aiPromptLoading}
        aiPromptPreview={viewer.aiPromptPreview}
        aiPromptError={viewer.aiPromptError}
        onToggleAiPromptPreview={() => void viewer.toggleAiPromptPreview()}
      />

      <NetworkLogModal
        isOpen={isNetworkLogOpen}
        onClose={() => setIsNetworkLogOpen(false)}
      />
    </>
  );
}
