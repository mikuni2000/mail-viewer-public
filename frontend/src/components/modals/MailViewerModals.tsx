'use client';

import React from 'react';
import {
  DraftSaveResult,
  FolderInfo,
  formatFolderDisplayName,
  MailDetail,
  NewMailNotice,
  OAuthProviderInfo,
  SendMailResult,
} from '../../types/mail';
import { ComposeInitialData } from '../../utils/composeHelpers';
import { MoveFolderModal } from './MoveFolderModal';
import { SortRuleModal } from './SortRuleModal';
import { Toast } from '../common/Toast';
import { ConfirmModal, ConfirmModalProps } from './ConfirmModal';
import { BatchOperationModal, BatchOperationModalProps } from './BatchOperationModal';
import { FolderInputModal } from './FolderInputModal';
import { NewMailNoticeModal } from './NewMailNoticeModal';
import { AddAccountModal } from './AddAccountModal';
import { ComposeModal } from './ComposeModal';
import { AiAnalysisModal } from './AiAnalysisModal';
import { AiMailAnalysis, AiPromptPreview } from '../../types/mail';

export interface MailViewerModalsProps {
  variant: 'pc' | 'mobile';
  folders: FolderInfo[];
  currentFolder: string;
  currentUsername: string;
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>;

  moveModalState: { isOpen: boolean; uids: number[]; sourceFolder: string } | null;
  setMoveModalState: (
    next: { isOpen: boolean; uids: number[]; sourceFolder: string } | null
  ) => void;
  handleMoveEmails: (targetFolder: string, uids?: number[], sourceFolder?: string) => void;

  isSortRuleModalOpen: boolean;
  setIsSortRuleModalOpen: (open: boolean) => void;
  handleBatchDispatchAll?: () => void;

  toast: { id?: number; message: string; type?: 'info' | 'success' | 'warning' | 'error' } | null;
  setToast: (
    toast: { id?: number; message: string; type?: 'info' | 'success' | 'warning' | 'error' } | null
  ) => void;

  confirmModalConfig: (Omit<ConfirmModalProps, 'onCancel'> & { onCancel?: () => void }) | null;
  setConfirmModalConfig: (
    config: (Omit<ConfirmModalProps, 'onCancel'> & { onCancel?: () => void }) | null
  ) => void;

  batchModalConfig: (Omit<BatchOperationModalProps, 'onClose'> & { onClose?: () => void }) | null;
  setBatchModalConfig: (
    config: (Omit<BatchOperationModalProps, 'onClose'> & { onClose?: () => void }) | null
  ) => void;

  folderModalConfig: { isOpen: boolean; mode: 'create' | 'rename' };
  setFolderModalConfig: React.Dispatch<
    React.SetStateAction<{ isOpen: boolean; mode: 'create' | 'rename' }>
  >;
  handleCreateFolder: (folderName: string) => Promise<{ success: boolean; error?: string }>;
  handleRenameFolder: (newFolderName: string) => Promise<{ success: boolean; error?: string }>;

  newMailNotice: NewMailNotice | null;
  refreshFromNewMailNotice: () => void;
  navigateToFolderFromNotice: (targetFolder: string) => void;
  dismissNewMailNotice: () => void;

  isAddAccountOpen: boolean;
  setIsAddAccountOpen: (open: boolean) => void;
  addAccountUsername: string;
  setAddAccountUsername: (u: string) => void;
  addAccountPassword: string;
  setAddAccountPassword: (p: string) => void;
  addAccountLoading: boolean;
  addAccountError: string;
  handleAddAccount: (e: React.FormEvent) => void;
  oauthProviders?: OAuthProviderInfo[];
  handleOAuthLogin?: (providerId: string) => void;

  isComposeOpen: boolean;
  composeInitialData: ComposeInitialData | null;
  closeCompose: () => void;
  handleMailSent: (result: SendMailResult) => void;
  handleDraftSaved: (result: DraftSaveResult) => void;

  isAiAnalysisModalOpen?: boolean;
  onCloseAiAnalysisModal?: () => void;
  onReanalyzeAiAnalysis?: () => void;
  aiAnalysisLoading?: boolean;
  aiAnalysisResult?: AiMailAnalysis | null;
  aiAnalysisError?: string;
  aiAnalysisSubject?: string;
  aiPromptOpen?: boolean;
  aiPromptLoading?: boolean;
  aiPromptPreview?: AiPromptPreview | null;
  aiPromptError?: string;
  onToggleAiPromptPreview?: () => void;
}

/**
 * PC版・モバイル版で共通利用するモーダル・トースト群のコンテナ。
 */
export function MailViewerModals({
  variant,
  folders,
  currentFolder,
  currentUsername,
  authFetch,
  moveModalState,
  setMoveModalState,
  handleMoveEmails,
  isSortRuleModalOpen,
  setIsSortRuleModalOpen,
  handleBatchDispatchAll,
  toast,
  setToast,
  confirmModalConfig,
  setConfirmModalConfig,
  batchModalConfig,
  setBatchModalConfig,
  folderModalConfig,
  setFolderModalConfig,
  handleCreateFolder,
  handleRenameFolder,
  newMailNotice,
  refreshFromNewMailNotice,
  navigateToFolderFromNotice,
  dismissNewMailNotice,
  isAddAccountOpen,
  setIsAddAccountOpen,
  addAccountUsername,
  setAddAccountUsername,
  addAccountPassword,
  setAddAccountPassword,
  addAccountLoading,
  addAccountError,
  handleAddAccount,
  oauthProviders = [],
  handleOAuthLogin,
  isComposeOpen,
  composeInitialData,
  closeCompose,
  handleMailSent,
  handleDraftSaved,
  isAiAnalysisModalOpen = false,
  onCloseAiAnalysisModal,
  onReanalyzeAiAnalysis,
  aiAnalysisLoading = false,
  aiAnalysisResult = null,
  aiAnalysisError = '',
  aiAnalysisSubject = '',
  aiPromptOpen = false,
  aiPromptLoading = false,
  aiPromptPreview = null,
  aiPromptError = '',
  onToggleAiPromptPreview,
}: MailViewerModalsProps) {
  return (
    <>
      {/* フォルダー移動ダイアログ */}
      {moveModalState?.isOpen && (
        <MoveFolderModal
          isOpen={moveModalState.isOpen}
          count={moveModalState.uids.length}
          currentFolder={moveModalState.sourceFolder}
          folders={folders}
          onClose={() => setMoveModalState(null)}
          onMove={(targetFolder) => {
            const uids = moveModalState.uids;
            const src = moveModalState.sourceFolder;
            setMoveModalState(null);
            handleMoveEmails(targetFolder, uids, src);
          }}
        />
      )}

      {/* 振り分け設定モーダル */}
      <SortRuleModal
        isOpen={isSortRuleModalOpen}
        folders={folders}
        authFetch={authFetch}
        currentFolder={currentFolder}
        currentFolderDisplayName={formatFolderDisplayName(
          currentFolder,
          folders.find((f) => f.fullName === currentFolder)?.role
        )}
        onClose={() => {
          setIsSortRuleModalOpen(false);
        }}
        onShowToast={(message) => setToast({ message, type: 'success' })}
        onSaveAndDispatch={handleBatchDispatchAll}
      />

      {/* トースト通知 */}
      {toast && (
        <Toast
          key={toast.id ?? toast.message}
          message={toast.message}
          type={toast.type}
          onClose={() => setToast(null)}
        />
      )}

      {/* 事前確認モーダル */}
      {confirmModalConfig?.isOpen && (
        <ConfirmModal
          isOpen={confirmModalConfig.isOpen}
          title={confirmModalConfig.title}
          message={confirmModalConfig.message}
          confirmLabel={confirmModalConfig.confirmLabel}
          cancelLabel={confirmModalConfig.cancelLabel}
          isDanger={confirmModalConfig.isDanger}
          onConfirm={confirmModalConfig.onConfirm}
          onCancel={() => setConfirmModalConfig(null)}
        />
      )}

      {/* 一括処理確認・プログレス＆結果モーダル（同一ダイアログでシームレス切替） */}
      {batchModalConfig?.isOpen && (
        <BatchOperationModal
          isOpen={batchModalConfig.isOpen}
          phase={batchModalConfig.phase}
          title={batchModalConfig.title}
          folders={folders}
          confirmMessage={batchModalConfig.confirmMessage}
          confirmLabel={batchModalConfig.confirmLabel}
          cancelLabel={batchModalConfig.cancelLabel}
          isDanger={batchModalConfig.isDanger}
          onConfirm={batchModalConfig.onConfirm}
          onCancel={batchModalConfig.onCancel}
          current={batchModalConfig.current}
          total={batchModalConfig.total}
          currentChunk={batchModalConfig.currentChunk}
          totalChunks={batchModalConfig.totalChunks}
          isAborting={batchModalConfig.isAborting}
          onAbort={batchModalConfig.onAbort}
          totalProcessed={batchModalConfig.totalProcessed}
          movedCount={batchModalConfig.movedCount}
          skippedCount={batchModalConfig.skippedCount}
          destinations={batchModalConfig.destinations}
          onClose={() => setBatchModalConfig(null)}
        />
      )}

      {/* フォルダー作成・名前変更入力モーダル */}
      <FolderInputModal
        isOpen={folderModalConfig.isOpen}
        mode={folderModalConfig.mode}
        currentFolder={currentFolder}
        onClose={() => setFolderModalConfig((prev) => ({ ...prev, isOpen: false }))}
        onSubmit={folderModalConfig.mode === 'create' ? handleCreateFolder : handleRenameFolder}
      />

      {/* 新着メール通知モーダル */}
      <NewMailNoticeModal
        notice={newMailNotice}
        onRefresh={refreshFromNewMailNotice}
        onNavigateFolder={navigateToFolderFromNotice}
        onClose={dismissNewMailNotice}
      />

      {/* アカウント・サーバー追加モーダル */}
      <AddAccountModal
        isOpen={isAddAccountOpen}
        onClose={() => setIsAddAccountOpen(false)}
        username={addAccountUsername}
        setUsername={setAddAccountUsername}
        password={addAccountPassword}
        setPassword={setAddAccountPassword}
        loading={addAccountLoading}
        error={addAccountError}
        onSubmit={handleAddAccount}
        oauthProviders={oauthProviders}
        onOAuthLogin={handleOAuthLogin}
      />

      {/* メール作成・送信コンポーザー */}
      <ComposeModal
        isOpen={isComposeOpen}
        variant={variant}
        initialData={composeInitialData}
        fromAddress={currentUsername}
        authFetch={authFetch}
        onClose={closeCompose}
        onSent={handleMailSent}
        onDraftSaved={handleDraftSaved}
      />

      {/* AI メール診断結果モーダル */}
      {onCloseAiAnalysisModal && (
        <AiAnalysisModal
          isOpen={isAiAnalysisModalOpen}
          onClose={onCloseAiAnalysisModal}
          onReanalyze={onReanalyzeAiAnalysis}
          loading={aiAnalysisLoading}
          result={aiAnalysisResult}
          error={aiAnalysisError}
          subject={aiAnalysisSubject}
          promptOpen={aiPromptOpen}
          promptLoading={aiPromptLoading}
          promptPreview={aiPromptPreview}
          promptError={aiPromptError}
          onTogglePromptPreview={onToggleAiPromptPreview}
        />
      )}
    </>
  );
}
