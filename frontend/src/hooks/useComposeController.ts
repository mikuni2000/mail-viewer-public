import { useCallback, useEffect, useMemo, useState } from 'react';
import {
  AccountSession,
  ComposeMode,
  DraftSaveResult,
  FolderInfo,
  MailDetail,
  SendMailResult,
  isDraftFolder,
  isSentFolder,
} from '../types/mail';
import { ComposeInitialData, buildComposeInitialData } from '../utils/composeHelpers';

interface UseComposeControllerParams {
  currentUsername: string;
  activeAccountId: string;
  accounts: AccountSession[];
  currentFolder: string;
  currentPage: number;
  folders: FolderInfo[];
  loadEmails: (folder: string, page: number, refresh?: boolean) => void;
  setToast: (toast: { message: string; type: 'info' | 'success' | 'warning' | 'error' } | null) => void;
}

export function useComposeController({
  currentUsername,
  activeAccountId,
  accounts,
  currentFolder,
  currentPage,
  folders,
  loadEmails,
  setToast,
}: UseComposeControllerParams) {
  const [isOpen, setIsOpen] = useState(false);
  const [initialData, setInitialData] = useState<ComposeInitialData | null>(null);

  const currentFolderRole = useMemo(() => {
    return folders.find((f) => f.fullName === currentFolder)?.role;
  }, [folders, currentFolder]);

  const isCurrentFolderDraft = useMemo(
    () => isDraftFolder(currentFolder, currentFolderRole),
    [currentFolder, currentFolderRole]
  );

  const openCompose = useCallback(
    (
      mode: ComposeMode,
      mailDetail?: MailDetail | null,
      overrides?: Partial<ComposeInitialData>
    ) => {
      // 本文・添付が未取得のまま開くと、空の内容で元の下書きを上書きしたり、本文や添付のないまま送ったりするため開かない
      if (mailDetail?.isPlaceholder) {
        setToast({
          message: 'メールの読み込みが完了していません。表示されてから操作してください',
          type: 'warning',
        });
        return;
      }
      setInitialData({
        ...buildComposeInitialData(mode, mailDetail, currentUsername),
        ...overrides,
        accountId: activeAccountId,
        fromAddress: currentUsername,
      });
      setIsOpen(true);
    },
    [activeAccountId, currentUsername, setToast]
  );

  const closeCompose = useCallback(() => {
    setIsOpen(false);
    setInitialData(null);
  }, []);

  // 作成元のアカウントが外れると保存も送信もできないため閉じる。
  // セッション切れ（アカウント一覧が空）では、同じアカウントで再ログインすれば続けられるよう残す
  const composeAccountId = initialData?.accountId;
  useEffect(() => {
    if (composeAccountId && accounts.length > 0 && !accounts.some((a) => a.id === composeAccountId)) {
      closeCompose();
    }
  }, [accounts, composeAccountId, closeCompose]);

  const handleMailSent = useCallback(
    (result: SendMailResult) => {
      setIsOpen(false);
      setInitialData(null);
      if (result.warning) {
        setToast({
          message: `メールを送信しました（注意: ${result.warning}）`,
          type: 'warning',
        });
      } else {
        setToast({
          message: 'メールを送信しました',
          type: 'success',
        });
      }
      if (isSentFolder(currentFolder, currentFolderRole) || isDraftFolder(currentFolder, currentFolderRole)) {
        loadEmails(currentFolder, currentPage, true);
      }
    },
    [currentFolder, currentFolderRole, currentPage, loadEmails, setToast]
  );

  const handleDraftSaved = useCallback(
    (_result: DraftSaveResult) => {
      setToast({
        message: '下書きを保存しました',
        type: 'success',
      });
      if (isDraftFolder(currentFolder, currentFolderRole)) {
        loadEmails(currentFolder, currentPage, true);
      }
    },
    [currentFolder, currentFolderRole, currentPage, loadEmails, setToast]
  );

  return {
    isComposeOpen: isOpen,
    composeInitialData: initialData,
    isCurrentFolderDraft,
    openCompose,
    closeCompose,
    handleMailSent,
    handleDraftSaved,
  };
}
