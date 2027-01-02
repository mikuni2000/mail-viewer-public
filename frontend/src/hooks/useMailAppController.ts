import { useCallback, useState } from 'react';
import { isTrashFolder } from '../types/mail';
import { useAppearance } from './useAppearance';
import { useMailViewer } from './useMailViewer';
import { useComposeController } from './useComposeController';

export interface UseMailAppControllerOptions {
  isMobile?: boolean;
}

/**
 * PC版・モバイル版ページで共通利用する表示設定・メールビューア状態・作成画面・
 * モーダル開閉状態をまとめるコントローラーフック。
 */
export function useMailAppController({ isMobile = false }: UseMailAppControllerOptions = {}) {
  const [isNetworkLogOpen, setIsNetworkLogOpen] = useState<boolean>(false);
  const [isSortRuleModalOpen, setIsSortRuleModalOpen] = useState<boolean>(false);
  const [folderModalConfig, setFolderModalConfig] = useState<{
    isOpen: boolean;
    mode: 'create' | 'rename';
  }>({ isOpen: false, mode: 'create' });
  const [moveModalState, setMoveModalState] = useState<{
    isOpen: boolean;
    uids: number[];
    sourceFolder: string;
  } | null>(null);

  // useAppearance の layoutMode を useMailViewer の isSinglePane に渡すため先に呼ぶ
  const appearance = useAppearance();
  const mailViewer = useMailViewer({
    appName: 'Mail Viewer',
    isSinglePane: !isMobile && appearance.layoutMode === 'single',
    isMobile,
  });

  const compose = useComposeController({
    currentUsername: mailViewer.currentUsername,
    activeAccountId: mailViewer.activeAccountId,
    accounts: mailViewer.accounts,
    currentFolder: mailViewer.currentFolder,
    currentPage: mailViewer.currentPage,
    folders: mailViewer.folders,
    loadEmails: mailViewer.loadEmails,
    setToast: mailViewer.setToast,
  });

  // 明示的なログアウトでは、作成中の内容を次の利用者へ残さない
  const viewer = {
    ...mailViewer,
    handleLogout: () => {
      compose.closeCompose();
      return mailViewer.handleLogout();
    },
  };

  const isTrash = isTrashFolder(
    viewer.currentFolder,
    viewer.folders.find((f) => f.fullName === viewer.currentFolder)?.role
  );

  // 表示中のメールを処理して次へ進むバーを使えるか
  const canTriage = Boolean(viewer.detail) && !viewer.isSentOrDraft && !isTrash;

  const openMoveModal = useCallback(
    (uids: number[], sourceFolder: string = viewer.currentFolder) => {
      setMoveModalState({ isOpen: true, uids, sourceFolder });
    },
    [viewer.currentFolder]
  );

  const openCreateFolderModal = useCallback(() => {
    setFolderModalConfig({ isOpen: true, mode: 'create' });
  }, []);

  const openRenameFolderModal = useCallback(() => {
    setFolderModalConfig({ isOpen: true, mode: 'rename' });
  }, []);

  const openAddAccountModal = useCallback(() => {
    mailViewer.setAddAccountServerId(mailViewer.servers[0]?.id || 'default');
    mailViewer.setAddAccountUsername('');
    mailViewer.setAddAccountPassword('');
    mailViewer.setIsAddAccountOpen(true);
  }, [mailViewer]);

  return {
    appearance,
    viewer,
    compose,
    isTrash,
    canTriage,
    isNetworkLogOpen,
    setIsNetworkLogOpen,
    isSortRuleModalOpen,
    setIsSortRuleModalOpen,
    folderModalConfig,
    setFolderModalConfig,
    moveModalState,
    setMoveModalState,
    openMoveModal,
    openCreateFolderModal,
    openRenameFolderModal,
    openAddAccountModal,
  };
}

export type MailAppController = ReturnType<typeof useMailAppController>;
