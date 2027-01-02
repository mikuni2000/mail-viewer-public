import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { renderHook, act } from '@testing-library/react';
import React from 'react';
import { QueryClientProvider } from '@tanstack/react-query';
import { useNewMailPolling } from './useNewMailPolling';
import { queryClient } from '../api/queryClient';
import { FolderInfo } from '../types/mail';
import { clearNetworkLogs, useNetworkLogs } from '../utils/networkActivity';

describe('useNewMailPolling', () => {
  const fetchSpy = vi.fn();
  const originalVisibilityState = Object.getOwnPropertyDescriptor(document, 'visibilityState');

  beforeEach(() => {
    vi.useFakeTimers();
    queryClient.clear();
    clearNetworkLogs();
    fetchSpy.mockReset();
    fetchSpy.mockImplementation(async () => new Response(JSON.stringify([]), {
      status: 200,
      headers: { 'Content-Type': 'application/json' },
    }));
    vi.spyOn(globalThis, 'fetch').mockImplementation(fetchSpy);
    Object.defineProperty(document, 'visibilityState', {
      configurable: true,
      get: () => 'visible',
    });
  });

  afterEach(() => {
    clearNetworkLogs();
    vi.useRealTimers();
    vi.restoreAllMocks();
    if (originalVisibilityState) {
      Object.defineProperty(document, 'visibilityState', originalVisibilityState);
    }
  });

  function setupHook(currentFolder = 'INBOX') {
    const wrapper = ({ children }: { children: React.ReactNode }) => (
      <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
    );
    return renderHook(() => {
      const [folders, setFolders] = React.useState<FolderInfo[]>([]);
      const [_foldersLoading, setFoldersLoading] = React.useState(false);
      const foldersLoadingRef = React.useRef(false);
      return useNewMailPolling({
        isLoggedIn: true,
        isMobile: false,
        activeAccountId: 'acc-1',
        currentFolder,
        folders,
        foldersLoadingRef,
        setFolders,
        setFoldersLoading,
        flushPendingSingleActions: async () => {},
        onFolderChange: () => {},
        onLoadFolderFirstPage: async () => {},
        showToast: () => {},
      });
    }, { wrapper });
  }

  /** 次の件数確認で返す、受信箱の新着件数 */
  function mockNewMail(recentCount: number) {
    fetchSpy.mockImplementation(async () => Response.json([
      { fullName: 'INBOX', name: 'INBOX', role: 'INBOX', holdsMessages: true, recentCount },
      { fullName: 'Work', name: 'Work', role: 'OTHER', holdsMessages: true },
    ]));
  }

  function requestedUrls(): string[] {
    return fetchSpy.mock.calls
      .map(([input]) => {
        if (typeof input === 'string') return input;
        if (input instanceof URL) return `${input.pathname}${input.search}`;
        return new URL(input.url).pathname + new URL(input.url).search;
      })
      .filter((url) => url.startsWith('/api/folders/counts'));
  }

  function requestedLabels(): string[] {
    const { result, unmount } = renderHook(() => useNetworkLogs());
    const labels = result.current
      .filter((entry) => entry.url.startsWith('/api/folders/counts'))
      .map((entry) => entry.label);
    unmount();
    return labels;
  }

  it('定期ポーリングでは background=true と自動確認中ラベルを使い、loadFolders や操作後更新では付けない', async () => {
    const { result } = setupHook();

    // loadFolders: background なし
    await act(async () => {
      await result.current.loadFolders();
    });
    expect(requestedUrls()[0]).toBe('/api/folders/counts');
    expect(requestedLabels()[0]).toBe('フォルダーの通数を取得中');

    // 操作後の loadFolderCounts(): background なし
    await act(async () => {
      await result.current.loadFolderCounts();
    });
    expect(requestedUrls()[1]).toBe('/api/folders/counts');
    expect(requestedLabels()[1]).toBe('フォルダーの通数を取得中');

    // 120 秒後の定期ポーリング: background=true が付く
    await act(async () => {
      await vi.advanceTimersByTimeAsync(120 * 1000);
    });
    expect(requestedUrls()[2]).toBe('/api/folders/counts?background=true');
    expect(requestedLabels()[2]).toBe('新着メールを自動確認中');
  });

  it('最初の確認の新着は一覧に含まれるものとし、その後の新着は件数を足して開き直しを促す', async () => {
    const { result } = setupHook();

    mockNewMail(12);
    await act(() => result.current.loadFolders());
    expect(result.current.newMailNotice).toEqual({ count: 12, isListed: true });

    mockNewMail(0);
    await act(() => result.current.loadFolderCounts());
    expect(result.current.newMailNotice).toEqual({ count: 12, isListed: true });

    mockNewMail(2);
    await act(() => result.current.loadFolderCounts());
    expect(result.current.newMailNotice).toEqual({ count: 14, isListed: false });

    act(() => result.current.dismissNewMailNotice());
    expect(result.current.newMailNotice).toBeNull();

    // 受信箱の更新と同時に見つかった新着は、更新後の一覧に含まれる
    act(() => result.current.resetNewMailNotice());
    mockNewMail(1);
    await act(() => result.current.loadFolderCounts());
    expect(result.current.newMailNotice).toEqual({ count: 1, isListed: true });
  });

  it('受信箱以外を開いているときの新着は、最初の確認でも受信箱を開くよう促す', async () => {
    const { result } = setupHook('Work');
    mockNewMail(3);
    await act(() => result.current.loadFolders());
    expect(result.current.newMailNotice).toEqual({ count: 3, isListed: false });
  });

  it('タブ復帰時の確認では background=true を付けず、確認中ラベルを使う', async () => {
    setupHook();

    // 60 秒以上経過後にタブ復帰
    await act(async () => {
      vi.advanceTimersByTime(61 * 1000);
      document.dispatchEvent(new Event('visibilitychange'));
      await Promise.resolve();
    });

    expect(requestedUrls()).toEqual(['/api/folders/counts']);
    expect(requestedLabels()).toEqual(['新着メールを確認中']);
  });
});
