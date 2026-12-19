'use client';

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
import { createAuthFetch } from '../utils/mailApi';
import { getFetchErrorMessage, trackedFetch } from '../utils/networkActivity';

export interface ConfirmModalConfig {
  isOpen: boolean;
  title: string;
  message: React.ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  isDanger?: boolean;
  onConfirm: () => void;
}

export interface UseAuthAccountsOptions {
  showToast: (message: string, type?: 'info' | 'success' | 'warning' | 'error') => void;
  setConfirmModalConfig: React.Dispatch<React.SetStateAction<ConfirmModalConfig | null>>;
  onAuthenticatedLoad: (folder: string, replaceHistory: boolean) => void;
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
    onAccountContextReset,
    onLogoutCleanup,
  });
  callbacksRef.current = {
    onAuthenticatedLoad,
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
      const statusRes = await trackedFetch('/api/status');
      if (statusRes.ok) {
        const statusData = await statusRes.json().catch(() => null);
        if (statusData) {
          sessionAlive = Boolean(statusData.loggedIn);
          statusAppLoggedIn = Boolean(statusData.appLoggedIn);
          statusAppUser = statusData.appUser ?? null;
        }
      }
    } catch {
      sessionAlive = false;
    }

    const canReauthSingleAccount = sessionAlive && accountsRef.current.length > 1;
    setConfirmModalConfig({
      isOpen: true,
      title: 'ログインが必要です',
      message: canReauthSingleAccount
        ? '現在のアカウントの認証が切れました。OKを押して再ログインしてください。'
        : 'セッションが切れました。OKを押してログイン画面へ戻ります。',
      confirmLabel: 'OK',
      onConfirm: () => {
        authErrorModalOpenRef.current = false;
        setConfirmModalConfig(null);
        if (canReauthSingleAccount) {
          setIsAddAccountOpen(true);
        } else {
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
        }
      },
    });
  }, [setConfirmModalConfig]);

  const authFetch = useCallback(
    async (input: RequestInfo | URL, init?: RequestInit, label?: string) => {
      const res = await createAuthFetch(() => activeAccountIdRef.current)(input, init, label);
      if (res.status === 401) {
        void handleAuthRequiredError();
      }
      return res;
    },
    [handleAuthRequiredError]
  );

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

      const res = await trackedFetch('/api/status');
      if (res.ok) {
        const data = await res.json();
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
        if (data.servers) {
          setServers(data.servers);
          if (data.servers.length > 0) {
            setSelectedServerId((prev) => prev || data.servers[0].id);
            setAddAccountServerId((prev) => prev || data.servers[0].id);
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
          setCurrentUsername(data.username);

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

  function handleOAuthLogin(providerId: string) {
    if (typeof window === 'undefined') return;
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
      const res = await trackedFetch('/api/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          serverId: sId,
          username: usernameInput.trim(),
          password: passwordInput,
        }),
      });

      const data = await res.json();
      if (res.ok && data.success) {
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
        setLoginError(data.error || '接続に失敗しました');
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
      const res = await trackedFetch('/api/logout', { method: 'POST' });
      if (res.ok) {
        const data = await res.json().catch(() => null);
        if (data && typeof data.logoutRedirectUrl === 'string') {
          logoutRedirectUrl = data.logoutRedirectUrl;
        }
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
      const res = await trackedFetch('/api/accounts/switch', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ accountId: targetAccountId }),
      });
      const data = await res.json();
      if (res.ok && data.success) {
        setActiveAccountId(data.activeAccountId);
        activeAccountIdRef.current = data.activeAccountId;
        setCurrentUsername(data.username);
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
      const res = await trackedFetch(`/api/accounts/${encodeURIComponent(targetAccountId)}`, {
        method: 'DELETE',
      });
      const data = await res.json();
      if (res.ok && data.success) {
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
            const newActiveAcc = (data.accounts as AccountSession[] | undefined)?.find(
              (a) => a.id === data.activeAccountId
            );
            if (newActiveAcc) {
              setCurrentUsername(newActiveAcc.username);
            }
            callbacksRef.current.onAccountContextReset();
          }
        }
      } else {
        showToast(data?.error || 'アカウントの削除に失敗しました', 'error');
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
      const sId = addAccountServerId || (servers[0]?.id || 'default');
      const res = await trackedFetch('/api/login', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          serverId: sId,
          username: addAccountUsername.trim(),
          password: addAccountPassword,
        }),
      });
      const data = await res.json();
      if (res.ok && data.success) {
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
        setAddAccountError(data.error || '接続に失敗しました');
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
    authFetch,
    handleAuthRequiredError,
    checkAuthStatus,
    handleLogin,
    handleOAuthLogin,
    handleLogout,
    handleSwitchAccount,
    handleRemoveAccount,
    handleAddAccount,
  };
}
