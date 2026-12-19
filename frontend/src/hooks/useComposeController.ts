import { useCallback, useMemo, useState } from 'react';
import {
  ComposeMode,
  DraftSaveResult,
  FolderInfo,
  MailDetail,
  SendMailResult,
  isDraftFolder,
  isSentFolder,
} from '../types/mail';
import { ComposeInitialData, buildComposeInitialData } from '../utils/composeHelpers';
import { createAuthFetch } from '../utils/mailApi';

interface UseComposeControllerParams {
  activeAccountId: string;
  currentUsername: string;
  currentFolder: string;
  currentPage: number;
  folders: FolderInfo[];
  loadEmails: (folder: string, page: number, refresh?: boolean) => void;
  setToast: (toast: { message: string; type: 'info' | 'success' | 'warning' | 'error' } | null) => void;
}

export function useComposeController({
  activeAccountId,
  currentUsername,
  currentFolder,
  currentPage,
  folders,
  loadEmails,
  setToast,
}: UseComposeControllerParams) {
  const [isOpen, setIsOpen] = useState(false);
  const [initialData, setInitialData] = useState<ComposeInitialData | null>(null);

  const authFetch = useMemo(
    () => createAuthFetch(() => activeAccountId),
    [activeAccountId]
  );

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
      const base = buildComposeInitialData(mode, mailDetail, currentUsername);
      setInitialData(overrides ? { ...base, ...overrides } : base);
      setIsOpen(true);
    },
    [currentUsername]
  );

  const closeCompose = useCallback(() => {
    setIsOpen(false);
    setInitialData(null);
  }, []);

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
    composeAuthFetch: authFetch,
    openCompose,
    closeCompose,
    handleMailSent,
    handleDraftSaved,
  };
}
