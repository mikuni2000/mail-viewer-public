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

  function setupHook() {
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
        currentFolder: 'INBOX',
        folders,
        foldersLoadingRef,
        setFolders,
        setFoldersLoading,
        flushPendingMoveAndDispatch: async () => {},
        onFolderChange: () => {},
        onLoadFolderFirstPage: async () => {},
        showToast: () => {},
      });
    }, { wrapper });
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
