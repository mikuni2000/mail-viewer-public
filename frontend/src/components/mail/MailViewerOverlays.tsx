import React from 'react';
import type { MailAppController } from '../../hooks/useMailAppController';
import { ActivityIndicator } from './ActivityIndicator';
import { MailContextMenu } from '../menu/MailContextMenu';
import { MailViewerModals } from '../modals/MailViewerModals';
import { NetworkLogModal } from '../modals/NetworkLogModal';

export interface MailViewerOverlaysProps {
  variant: 'pc' | 'mobile';
  controller: MailAppController;
}

/**
 * PC版・モバイル版で共通の右クリックメニュー・各種モーダル群と、画面下部の処理状況の表示。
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

  const dispatchSelectedAfterSave = viewer.checkedUids.size > 1;

  return (
    <>
      {/* スマホ版の詳細では、本文と処理バーに重ねない */}
      {!(variant === 'mobile' && viewer.viewMode === 'detail') && (
        <ActivityIndicator viewer={viewer} />
      )}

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
        moveModalState={moveModalState}
        setMoveModalState={setMoveModalState}
        handleMoveEmails={viewer.handleMoveEmails}
        isSortRuleModalOpen={isSortRuleModalOpen}
        setIsSortRuleModalOpen={setIsSortRuleModalOpen}
        // 一覧に出ている振り分け先の表示を、保存した設定に合わせる。続けて振り分けられるよう、選択は残す
        onSortRulesSaved={() => void viewer.reloadKeepingSelection()}
        onSortRulesSavedAndDispatch={() =>
          void (dispatchSelectedAfterSave
            ? viewer.handleDispatchEmails()
            : viewer.handleBatchDispatchAll(viewer.currentFolder))
        }
        sortRulesSaveAndDispatchLabel={
          dispatchSelectedAfterSave ? '保存後に選択分を振り分け' : '保存後に全件振り分け'
        }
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
