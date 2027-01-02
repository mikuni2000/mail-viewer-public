import React from 'react';
import { afterEach, describe, expect, it } from 'vitest';
import { act, renderHook, waitFor } from '@testing-library/react';
import { QueryClientProvider } from '@tanstack/react-query';
import { clearAccountQueries, queryClient } from '../api/queryClient';
import { queryKeys } from '../api/queries';
import type { FolderInfo } from '../types/mail';
import { useFolderState } from './useFolderState';

const wrapper = ({ children }: { children: React.ReactNode }) => (
  <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
);

afterEach(() => {
  queryClient.clear();
});

describe('useFolderState', () => {
  it('reads and updates folders via TanStack Query cache and resets on clearAccountQueries', async () => {
    const { result } = renderHook(() => useFolderState(), { wrapper });
    expect(result.current.folders).toEqual([]);

    const inbox: FolderInfo = {
      fullName: 'INBOX',
      name: 'INBOX',
      holdsMessages: true,
      role: 'INBOX',
      messageCount: 12,
      unreadCount: 4,
    };

    act(() => {
      result.current.setFolders([inbox]);
    });

    await waitFor(() => {
      expect(result.current.folders).toEqual([inbox]);
    });
    expect(queryClient.getQueryData(queryKeys.folderCounts)).toEqual([inbox]);

    act(() => {
      result.current.setFolders((prev) =>
        prev.map((f) => (f.fullName === 'INBOX' ? { ...f, unreadCount: 3 } : f))
      );
    });
    await waitFor(() => {
      expect(result.current.folders[0]?.unreadCount).toBe(3);
    });

    act(() => {
      clearAccountQueries();
    });
    await waitFor(() => {
      expect(result.current.folders).toEqual([]);
    });
  });
});
