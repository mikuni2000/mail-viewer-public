import React from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, renderHook, waitFor } from '@testing-library/react';
import { QueryClientProvider, useQuery } from '@tanstack/react-query';
import { queryClient } from '../api/queryClient';
import { debugInfoQuery, queryKeys } from '../api/queries';
import { clearNetworkLogs, trackedFetch, useNetworkLogs } from '../utils/networkActivity';
import { useMailViewer } from './useMailViewer';

const NETWORK_LOG_KEY = 'mail_viewer_network_logs_v1';
const accounts = [
  { id: 'acc-1', username: 'user-a', active: true },
  { id: 'acc-2', username: 'user-b', active: false },
];

describe('useMailViewer の利用者情報の破棄', () => {
  let activeAccountId: string;
  let sessionExpired: boolean;
  /** ステータス上はログイン中のまま、メール API だけが 401 を返す状態 */
  let unauthorizedOnly: boolean;

  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), {
      status,
      headers: { 'Content-Type': 'application/json' },
    });

  function respond(path: string): Response {
    if (path === '/api/status') {
      return json(
        sessionExpired ? { loggedIn: false } : { loggedIn: true, username: 'user-a', activeAccountId, accounts }
      );
    }
    if (path === '/api/logout') return json({ success: true });
    if (path.startsWith('/api/accounts')) {
      activeAccountId = 'acc-2';
      return json({ success: true, activeAccountId, username: 'user-b', accounts });
    }
    if (sessionExpired || unauthorizedOnly) return json({ message: 'unauthorized' }, 401);
    if (path === '/api/folders/counts') {
      // 新着があるのは切替前のアカウントだけ
      return json([
        {
          fullName: 'INBOX',
          name: 'INBOX',
          role: 'INBOX',
          holdsMessages: true,
          recentCount: activeAccountId === 'acc-1' ? 1 : 0,
        },
      ]);
    }
    if (path === '/api/messages/stream') {
      return new Response('event: done\ndata: {}\n\n', {
        headers: { 'Content-Type': 'text/event-stream' },
      });
    }
    return json({});
  }

  beforeEach(() => {
    activeAccountId = 'acc-1';
    sessionExpired = false;
    unauthorizedOnly = false;
    queryClient.clear();
    clearNetworkLogs();
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const raw = input instanceof Request ? input.url : String(input);
      return respond(new URL(raw, window.location.origin).pathname);
    });
  });

  afterEach(() => {
    vi.restoreAllMocks();
    queryClient.clear();
    clearNetworkLogs();
    window.history.replaceState({}, '', '/');
  });

  function renderViewer() {
    return renderHook(
      () => ({
        viewer: useMailViewer({ appName: 'test' }),
        // 閉じた診断情報モーダルと同じ購読状態
        debugInfo: useQuery({ ...debugInfoQuery(), enabled: false }).data,
        logs: useNetworkLogs(),
      }),
      {
        wrapper: ({ children }: { children: React.ReactNode }) => (
          <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
        ),
      }
    );
  }

  async function setupLoggedIn() {
    const { result } = renderViewer();
    await waitFor(() => expect(result.current.viewer.newMailNotice).not.toBeNull());
    await act(async () => {
      queryClient.setQueryData(queryKeys.debugInfo, { env: { user: 'user-a' } });
      queryClient.setQueryData(['domain-info', 'example.com'], { domain: 'example.com' });
      await result.current.viewer.loadEmails('INBOX', 1, false, 'secret-keyword');
    });
    expect(result.current.debugInfo).toBeDefined();
    expect(window.sessionStorage.getItem(NETWORK_LOG_KEY)).toContain('secret-keyword');
    return result;
  }

  function expectNetworkLogsCleared(logs: { url: string }[]) {
    expect(logs.some((log) => log.url.includes('secret-keyword'))).toBe(false);
    expect(window.sessionStorage.getItem(NETWORK_LOG_KEY) ?? '').not.toContain('secret-keyword');
  }

  it('アカウント切替時に新着通知と診断情報を破棄し、ドメイン情報と通信ログは保持する', async () => {
    const result = await setupLoggedIn();

    await act(async () => {
      await result.current.viewer.handleSwitchAccount('acc-2');
    });

    expect(result.current.viewer.activeAccountId).toBe('acc-2');
    expect(result.current.viewer.newMailNotice).toBeNull();
    expect(result.current.debugInfo).toBeUndefined();
    expect(queryClient.getQueryData(['domain-info', 'example.com'])).toBeDefined();
    expect(result.current.logs.some((log) => log.url.includes('secret-keyword'))).toBe(true);
  });

  it('待機中の削除・振り分けは、アカウントを切り替える前に送り切る', async () => {
    const result = await setupLoggedIn();
    const fetchMock = vi.mocked(globalThis.fetch);
    fetchMock.mockClear();

    await act(async () => {
      void result.current.viewer.handleDeleteEmails([1], 'INBOX');
      void result.current.viewer.handleDispatchEmails([2], 'INBOX');
      await result.current.viewer.handleSwitchAccount('acc-2');
    });

    const paths = fetchMock.mock.calls.map(([input]) =>
      new URL(input instanceof Request ? input.url : String(input), window.location.origin).pathname
    );
    expect(paths.slice(0, 3)).toEqual([
      '/api/messages/batch-delete',
      '/api/messages/batch-dispatch',
      expect.stringMatching(/^\/api\/accounts/),
    ]);
  });

  it('ログアウト時に新着通知・診断情報・通信ログを破棄する', async () => {
    const result = await setupLoggedIn();

    await act(async () => {
      await result.current.viewer.handleLogout();
    });

    expect(result.current.viewer.isLoggedIn).toBe(false);
    expect(result.current.viewer.newMailNotice).toBeNull();
    expect(result.current.debugInfo).toBeUndefined();
    expectNetworkLogsCleared(result.current.logs);
  });

  it.each(['onConfirm', 'onCancel'] as const)(
    'セッション切れの確認を %s で閉じたときも新着通知・診断情報・通信ログを破棄する',
    async (closeAction) => {
      const result = await setupLoggedIn();

      sessionExpired = true;
      await act(async () => {
        await result.current.viewer.loadFolderCounts();
      });
      await waitFor(() => expect(result.current.viewer.confirmModalConfig).not.toBeNull());
      await act(async () => {
        result.current.viewer.confirmModalConfig?.[closeAction]?.();
      });

      expect(result.current.viewer.isLoggedIn).toBe(false);
      expect(result.current.viewer.newMailNotice).toBeNull();
      expect(result.current.debugInfo).toBeUndefined();
      expectNetworkLogsCleared(result.current.logs);
    }
  );

  it('1 アカウントだけの認証切れをキャンセルしても破棄せず、次の 401 で再び確認する', async () => {
    const result = await setupLoggedIn();
    const triggerUnauthorized = async () => {
      await act(async () => {
        await result.current.viewer.loadFolderCounts();
      });
      await waitFor(() => expect(result.current.viewer.confirmModalConfig).not.toBeNull());
    };

    unauthorizedOnly = true;
    await triggerUnauthorized();
    act(() => result.current.viewer.confirmModalConfig?.onCancel?.());

    expect(result.current.viewer.confirmModalConfig).toBeNull();
    expect(result.current.viewer.isLoggedIn).toBe(true);
    expect(result.current.debugInfo).toBeDefined();
    await triggerUnauthorized();
  });

  it('未ログインの状態で読み込んだときは、残っている通信ログを破棄する', async () => {
    sessionExpired = true;
    await trackedFetch('/api/messages/stream?q=secret-keyword');
    expect(window.sessionStorage.getItem(NETWORK_LOG_KEY)).toContain('secret-keyword');

    const { result } = renderViewer();

    await waitFor(() => expect(result.current.viewer.authChecked).toBe(true));
    expectNetworkLogsCleared(result.current.logs);
  });
});
