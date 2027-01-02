import React, { useState, useEffect, useRef, useCallback } from 'react';
import {
  ServerConfig,
  AccountSession,
  OAuthProviderInfo,
  AppUserInfo,
  setDmarcSupportDate,
  setArchiveFolderPatterns,
  setFolderPatterns,
  getUrlFolder,
  getFolderQueryString,
} from '../types/mail';
import { apiErrorMessage, configureApiSession } from '../api/client';
import { authApi } from '../api/mailService';
import { clearNetworkLogs, getFetchErrorMessage } from '../utils/networkActivity';
import type { ConfirmModalConfig, ToastType } from './useToast';

export type { ConfirmModalConfig };

export interface UseAuthAccountsOptions {
  showToast: (message: string, type?: ToastType) => void;
  setConfirmModalConfig: React.Dispatch<React.SetStateAction<ConfirmModalConfig | null>>;
  onAuthenticatedLoad: (folder: string, replaceHistory: boolean) => void;
  /** アカウントが変わる直前。待機中の操作を、元のアカウントで送り切るために待つ */
  onBeforeAccountChange: () => Promise<unknown>;
  onAccountContextReset: () => void;
  onLogoutCleanup: () => void;
}

/**
 * 認証状態・マルチアカウント切り替え・ログイン/ログアウト・401再認証フローを管理するフック。
 */
export function useAuthAccounts({
  showToast,
  setConfirmModalConfig,
  onAuthenticatedLoad,
  onBeforeAccountChange,
  onAccountContextReset,
  onLogoutCleanup,
}: UseAuthAccountsOptions) {
  const [isLoggedIn, setIsLoggedIn] = useState<boolean>(false);
  const [authChecked, setAuthChecked] = useState<boolean>(false);
  const [currentUsername, setCurrentUsername] = useState<string>('');
  const [servers, setServers] = useState<ServerConfig[]>([]);
  const [oauthProviders, setOauthProviders] = useState<OAuthProviderInfo[]>([]);
  const [appLoggedIn, setAppLoggedIn] = useState<boolean>(false);
  const [appUser, setAppUser] = useState<AppUserInfo | null>(null);
  const [accounts, setAccounts] = useState<AccountSession[]>([]);
  const [activeAccountId, setActiveAccountId] = useState<string>('');
  const [aiAnalysisEnabled, setAiAnalysisEnabled] = useState<boolean>(false);
  const activeAccountIdRef = useRef<string>('');

  // ログインフォーム
  const [selectedServerId, setSelectedServerId] = useState<string>('');
  const [usernameInput, setUsernameInput] = useState<string>('');
  const [passwordInput, setPasswordInput] = useState<string>('');
  const [loginLoading, setLoginLoading] = useState<boolean>(false);
  const [loginError, setLoginError] = useState<string>('');

  // アカウント追加モーダル
  const [isAddAccountOpen, setIsAddAccountOpen] = useState<boolean>(false);
  const [addAccountServerId, setAddAccountServerId] = useState<string>('');
  const [addAccountUsername, setAddAccountUsername] = useState<string>('');
  const [addAccountPassword, setAddAccountPassword] = useState<string>('');
  const [addAccountLoading, setAddAccountLoading] = useState<boolean>(false);
  const [addAccountError, setAddAccountError] = useState<string>('');

  const callbacksRef = useRef({
    onAuthenticatedLoad,
    onBeforeAccountChange,
    onAccountContextReset,
    onLogoutCleanup,
  });
  callbacksRef.current = {
    onAuthenticatedLoad,
    onBeforeAccountChange,
    onAccountContextReset,
    onLogoutCleanup,
  };

  useEffect(() => {
    activeAccountIdRef.current = activeAccountId;
  }, [activeAccountId]);

  const authErrorModalOpenRef = useRef<boolean>(false);
  const accountsRef = useRef<AccountSession[]>([]);
  useEffect(() => {
    accountsRef.current = accounts;
  }, [accounts]);

  const handleAuthRequiredError = useCallback(async () => {
    if (authErrorModalOpenRef.current) return;
    authErrorModalOpenRef.current = true;

    let sessionAlive = false;
    let statusAppLoggedIn = false;
    let statusAppUser: AppUserInfo | null = null;
    try {
      const { data, response } = await authApi.getStatus();
      if (response.ok && data) {
        sessionAlive = Boolean(data.loggedIn);
        statusAppLoggedIn = Boolean(data.appLoggedIn);
        statusAppUser = data.appUser ?? null;
      }
    } catch {
      sessionAlive = false;
    }

    const canReauthSingleAccount = sessionAlive && accountsRef.current.length > 1;
    const closeModal = () => {
      authErrorModalOpenRef.current = false;
      setConfirmModalConfig(null);
    };
    const returnToLogin = () => {
      closeModal();
      setIsLoggedIn(false);
      setAppLoggedIn(statusAppLoggedIn);
      setAppUser(statusAppLoggedIn ? statusAppUser : null);
      if (!sessionAlive) {
        setAccounts([]);
        setActiveAccountId('');
        activeAccountIdRef.current = '';
        setCurrentUsername('');
      }
      callbacksRef.current.onLogoutCleanup();
    };
    setConfirmModalConfig({
      isOpen: true,
      title: 'ログインが必要です',
      message: canReauthSingleAccount
        ? '現在のアカウントの認証が切れました。OKを押して再ログインしてください。'
        : 'セッションが切れました。OKを押してログイン画面へ戻ります。',
      confirmLabel: 'OK',
      onConfirm: canReauthSingleAccount
        ? () => {
            closeModal();
            setIsAddAccountOpen(true);
          }
        : returnToLogin,
      // セッション切れは、どの閉じ方でも前の利用者の情報を破棄してログイン画面へ戻す
      onCancel: canReauthSingleAccount ? closeModal : returnToLogin,
    });
  }, [setConfirmModalConfig]);

  useEffect(() => {
    configureApiSession({
      getActiveAccountId: () => activeAccountIdRef.current,
      onUnauthorized: () => void handleAuthRequiredError(),
    });
  }, [handleAuthRequiredError]);

  async function checkAuthStatus() {
    try {
      let oauthErrorMessage = '';
      if (typeof window !== 'undefined') {
        const params = new URLSearchParams(window.location.search);
        const rawOauthErr = params.get('oauthError');
        if (rawOauthErr) {
          oauthErrorMessage = rawOauthErr;
          params.delete('oauthError');
          const nextSearch = params.toString();
          const cleanedUrl = `${window.location.pathname}${nextSearch ? `?${nextSearch}` : ''}${window.location.hash}`;
          window.history.replaceState(window.history.state, '', cleanedUrl);
        }
      }

      const { data, response } = await authApi.getStatus();
      if (response.ok && data) {
        if (data.dmarcSupportDate !== undefined) {
          setDmarcSupportDate(data.dmarcSupportDate);
        }
        if (data.aiAnalysisEnabled !== undefined) {
          setAiAnalysisEnabled(Boolean(data.aiAnalysisEnabled));
        }
        if (data.folderPatterns) {
          setFolderPatterns(data.folderPatterns);
        } else if (data.archiveFolderPatterns !== undefined) {
          setArchiveFolderPatterns(data.archiveFolderPatterns);
        }
        if (data.oauthProviders) {
          setOauthProviders(data.oauthProviders);
        }
        setAppLoggedIn(Boolean(data.appLoggedIn));
        setAppUser(data.appUser ?? null);
        if (!data.loggedIn && !data.appLoggedIn) {
          // セッション切れのまま再読み込みした場合に、前の利用者の通信ログを残さない
          clearNetworkLogs();
        }
        if (data.servers) {
          const validServers = data.servers.filter(
            (s): s is ServerConfig => Boolean(s.id && s.host)
          );
          setServers(validServers);
          if (validServers.length > 0) {
            setSelectedServerId((prev) => prev || validServers[0].id);
            setAddAccountServerId((prev) => prev || validServers[0].id);
          }
        }
        if (data.accounts) {
          setAccounts(data.accounts);
        }
        if (data.activeAccountId) {
          setActiveAccountId(data.activeAccountId);
          activeAccountIdRef.current = data.activeAccountId;
        }
        if (data.loggedIn) {
          setIsLoggedIn(true);
          setCurrentUsername(data.username ?? '');

          const initialFolder = getUrlFolder() || 'INBOX';
          const pathname = typeof window !== 'undefined' ? window.location.pathname : '';
          const newUrl = `${pathname}${getFolderQueryString(initialFolder)}`;
          window.history.replaceState({ folder: initialFolder }, '', newUrl);
          callbacksRef.current.onAuthenticatedLoad(initialFolder, true);
          if (oauthErrorMessage) {
            showToast(oauthErrorMessage, 'error');
          }
        } else if (oauthErrorMessage) {
          setLoginError(oauthErrorMessage);
        }
      } else if (oauthErrorMessage) {
        setLoginError(oauthErrorMessage);
      }
    } catch (e) {
      console.error('Failed to check auth status', e);
    } finally {
      setAuthChecked(true);
    }
  }

  async function handleOAuthLogin(providerId: string) {
    if (typeof window === 'undefined') return;
    await callbacksRef.current.onBeforeAccountChange();
    const returnTo = window.location.pathname || '/';
    window.location.assign(
      `/api/oauth2/authorize/${encodeURIComponent(providerId)}?returnTo=${encodeURIComponent(returnTo)}`
    );
  }

  async function handleLogin(e: React.FormEvent) {
    e.preventDefault();
    setLoginError('');
    setLoginLoading(true);

    try {
      const sId = selectedServerId || (servers[0]?.id || 'default');
      const { data, error, response } = await authApi.login({
        serverId: sId,
        username: usernameInput.trim(),
        password: passwordInput,
      });

      if (response.ok && data?.success) {
        setIsLoggedIn(true);
        setCurrentUsername(data.username);
        if (data.accounts) {
          setAccounts(data.accounts);
        }
        if (data.accountId) {
          setActiveAccountId(data.accountId);
          activeAccountIdRef.current = data.accountId;
        }

        const folder = getUrlFolder() || 'INBOX';
        const pathname = typeof window !== 'undefined' ? window.location.pathname : '';
        const newUrl = `${pathname}${getFolderQueryString(folder)}`;
        window.history.pushState({ folder }, '', newUrl);
        callbacksRef.current.onAuthenticatedLoad(folder, false);
      } else {
        setLoginError(apiErrorMessage(error ?? data, '接続に失敗しました'));
      }
    } catch (err) {
      setLoginError(getFetchErrorMessage(err, 'サーバーとの通信に失敗しました'));
    } finally {
      setLoginLoading(false);
    }
  }

  async function handleLogout() {
    let logoutRedirectUrl = '';
    try {
      await callbacksRef.current.onBeforeAccountChange();
      const { data, response } = await authApi.logout();
      if (response.ok && data && typeof data.logoutRedirectUrl === 'string') {
        logoutRedirectUrl = data.logoutRedirectUrl;
      }
    } finally {
      setIsLoggedIn(false);
      setAppLoggedIn(false);
      setAppUser(null);
      setCurrentUsername('');
      setActiveAccountId('');
      activeAccountIdRef.current = '';
      setAccounts([]);
      callbacksRef.current.onLogoutCleanup();
      if (logoutRedirectUrl && typeof window !== 'undefined') {
        window.location.assign(logoutRedirectUrl);
      } else if (typeof window !== 'undefined') {
        window.history.pushState({}, '', window.location.pathname);
      }
    }
  }

  async function handleSwitchAccount(targetAccountId: string) {
    if (targetAccountId === activeAccountId) return;
    try {
      await callbacksRef.current.onBeforeAccountChange();
      const { data, response } = await authApi.switchAccount(targetAccountId);
      if (response.ok && data?.success) {
        setActiveAccountId(data.activeAccountId);
        activeAccountIdRef.current = data.activeAccountId;
        setCurrentUsername(data.username ?? '');
        if (data.accounts) {
          setAccounts(data.accounts);
        }
        callbacksRef.current.onAccountContextReset();
      }
    } catch (err) {
      console.error('Failed to switch account', err);
      showToast(getFetchErrorMessage(err, 'アカウントの切り替えに失敗しました'), 'error');
    }
  }

  function handleRemoveAccount(targetAccountId: string) {
    if (accounts.length <= 1) {
      showToast('最後のアカウントは削除できません。ログアウトをご利用ください', 'warning');
      return;
    }
    const targetAcc = accounts.find((a) => a.id === targetAccountId);
    const displayName = targetAcc?.username || targetAccountId;

    setConfirmModalConfig({
      isOpen: true,
      title: 'アカウントの削除',
      message: `「${displayName}」をメニューから削除（ログアウト）してもよろしいですか？`,
      confirmLabel: '削除する',
      cancelLabel: 'キャンセル',
      isDanger: true,
      onConfirm: () => {
        setConfirmModalConfig(null);
        void executeRemoveAccount(targetAccountId, displayName);
      },
    });
  }

  async function executeRemoveAccount(targetAccountId: string, displayName: string) {
    try {
      await callbacksRef.current.onBeforeAccountChange();
      const { data, error, response } = await authApi.removeAccount(targetAccountId);
      if (response.ok && data?.success) {
        showToast(`「${displayName}」を削除しました`, 'success');
        if (data.remainingCount === 0) {
          handleLogout();
        } else {
          if (data.accounts) {
            setAccounts(data.accounts);
          }
          if (data.activeAccountId && data.activeAccountId !== activeAccountId) {
            setActiveAccountId(data.activeAccountId);
            activeAccountIdRef.current = data.activeAccountId;
            const newActiveAcc = data.accounts?.find((a) => a.id === data.activeAccountId);
            if (newActiveAcc) {
              setCurrentUsername(newActiveAcc.username);
            }
            callbacksRef.current.onAccountContextReset();
          }
        }
      } else {
        showToast(apiErrorMessage(error ?? data, 'アカウントの削除に失敗しました'), 'error');
      }
    } catch (err) {
      console.error('Failed to remove account', err);
      showToast(getFetchErrorMessage(err, 'アカウントの削除に失敗しました'), 'error');
    }
  }

  async function handleAddAccount(e: React.FormEvent) {
    e.preventDefault();
    setAddAccountError('');
    setAddAccountLoading(true);
    try {
      await callbacksRef.current.onBeforeAccountChange();
      const sId = addAccountServerId || (servers[0]?.id || 'default');
      const { data, error, response } = await authApi.login({
        serverId: sId,
        username: addAccountUsername.trim(),
        password: addAccountPassword,
      });
      if (response.ok && data?.success) {
        setIsLoggedIn(true);
        setCurrentUsername(data.username);
        if (data.accounts) {
          setAccounts(data.accounts);
        }
        if (data.accountId) {
          setActiveAccountId(data.accountId);
          activeAccountIdRef.current = data.accountId;
        }
        setIsAddAccountOpen(false);
        setAddAccountUsername('');
        setAddAccountPassword('');
        setAddAccountError('');
        callbacksRef.current.onAccountContextReset();
      } else {
        setAddAccountError(apiErrorMessage(error ?? data, '接続に失敗しました'));
      }
    } catch (err) {
      setAddAccountError(getFetchErrorMessage(err, 'サーバーとの通信に失敗しました'));
    } finally {
      setAddAccountLoading(false);
    }
  }

  return {
    isLoggedIn,
    setIsLoggedIn,
    authChecked,
    currentUsername,
    servers,
    oauthProviders,
    appLoggedIn,
    appUser,
    accounts,
    activeAccountId,
    aiAnalysisEnabled,
    selectedServerId,
    setSelectedServerId,
    isAddAccountOpen,
    setIsAddAccountOpen,
    addAccountServerId,
    setAddAccountServerId,
    addAccountUsername,
    setAddAccountUsername,
    addAccountPassword,
    setAddAccountPassword,
    addAccountLoading,
    addAccountError,
    usernameInput,
    setUsernameInput,
    passwordInput,
    setPasswordInput,
    loginLoading,
    loginError,
    checkAuthStatus,
    handleLogin,
    handleOAuthLogin,
    handleLogout,
    handleSwitchAccount,
    handleRemoveAccount,
    handleAddAccount,
  };
}
