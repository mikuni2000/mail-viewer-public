import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, renderHook, waitFor } from '@testing-library/react';
import { queryClient } from '../api/queryClient';
import { queryKeys } from '../api/queries';
import { detailCache } from '../api/detailCache';
import type { FolderInfo, MailDetail, MailSummary } from '../types/mail';
import { useMailListStream } from './useMailListStream';

function sseResponse(events: string[]): Response {
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      for (const e of events) {
        controller.enqueue(encoder.encode(e));
      }
      controller.close();
    },
  });
  return new Response(stream, {
    status: 200,
    headers: { 'Content-Type': 'text/event-stream' },
  });
}

const sampleSummary = (uid: number, seen = false): MailSummary => ({
  uid,
  subject: `Mail ${uid}`,
  from: `sender${uid}@example.com`,
  sentDate: '2026-12-20T00:00:00Z',
  seen,
  flagged: false,
  hasAttachment: false,
  fromCache: false,
  hasOneClickUnsubscribe: false,
});

afterEach(() => {
  vi.restoreAllMocks();
  queryClient.clear();
});

describe('useMailListStream', () => {
  it('streams chunks into state and TanStack Query cache, and syncs optimistic setEmails updates', async () => {
    const email1 = sampleSummary(10, false);
    const email2 = sampleSummary(11, true);
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      sseResponse([
        'event: meta\ndata: {"page":1,"size":50,"totalMessages":2,"totalPages":1,"hasPrevious":false,"hasNext":false,"folderTotalMessages":2,"folderUnreadMessages":1,"sortSupported":true}\n\n',
        `event: chunk\ndata: {"chunkIndex":0,"emails":[${JSON.stringify(email1)}]}\n\n`,
        `event: chunk\ndata: {"chunkIndex":1,"emails":[${JSON.stringify(email2)}]}\n\n`,
        'event: done\ndata: {}\n\n',
      ])
    );

    const setFolders = vi.fn();
    const setCheckedUids = vi.fn();
    const setSortSupported = vi.fn();
    const loadFolders = vi.fn(async () => {});

    const { result } = renderHook(() =>
      useMailListStream({
        currentFolder: 'INBOX',
        activeQuery: '',
        activeSince: '3m',
        activeTarget: 'header',
        activeOffset: 0,
        sortOrder: 'arrival',
        activeCondition: 'all',
        setFolders,
        setCheckedUids,
        setSortSupported,
        loadFolders,
        flushPendingSingleActionsRef: { current: async () => {} },
        replenishFromPrefetchRef: { current: (list) => list },
        listScrollRef: { current: null },
        savedListScrollTopRef: { current: 120 },
      })
    );

    await act(async () => {
      await result.current.loadEmails('INBOX', 1);
    });

    expect(result.current.emails).toHaveLength(2);
    expect(result.current.emailsLoading).toBe(false);
    expect(result.current.emailsStreaming).toBe(false);
    expect(result.current.totalMessages).toBe(2);
    expect(setSortSupported).toHaveBeenCalledWith(true);

    const listKey = queryKeys.mailList({
      folder: 'INBOX',
      page: 1,
      query: '',
      since: '3m',
      target: 'header',
      offset: 0,
      sort: 'arrival',
      condition: 'all',
    });
    expect(queryClient.getQueryData(listKey)).toMatchObject({
      emails: [email1, email2],
    });

    // 楽観更新 (setEmails) も emailsRef と Query キャッシュの両方へ反映される
    act(() => {
      result.current.setEmails((prev) =>
        prev.map((m) => (m.uid === 10 ? { ...m, seen: true } : m))
      );
    });
    expect(result.current.emails[0].seen).toBe(true);
    expect(result.current.emailsRef.current[0].seen).toBe(true);
    expect(queryClient.getQueryData<{ emails: MailSummary[] }>(listKey)?.emails[0].seen).toBe(true);
  });

  it('選択を残して読み直すと、一覧から消えたメールの選択だけを外す', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      sseResponse([
        'event: meta\ndata: {"page":1,"size":50,"totalMessages":1,"totalPages":1}\n\n',
        `event: chunk\ndata: {"chunkIndex":0,"emails":[${JSON.stringify(sampleSummary(10))}]}\n\n`,
        'event: done\ndata: {}\n\n',
      ])
    );
    let checked = new Set([10, 11]);
    const { result } = renderHook(() =>
      useMailListStream({
        currentFolder: 'INBOX',
        activeQuery: '',
        activeSince: '3m',
        activeTarget: 'header',
        activeOffset: 0,
        sortOrder: 'arrival',
        activeCondition: 'all',
        setFolders: vi.fn(),
        setCheckedUids: (next) => {
          checked = typeof next === 'function' ? next(checked) : next;
        },
        setSortSupported: vi.fn(),
        loadFolders: vi.fn(async () => {}),
        flushPendingSingleActionsRef: { current: async () => {} },
        replenishFromPrefetchRef: { current: (list) => list },
        listScrollRef: { current: null },
        savedListScrollTopRef: { current: 0 },
      })
    );

    await act(() => result.current.reloadKeepingSelection());

    expect([...checked]).toEqual([10]);
  });

  it('clears detail cache and reloads folders when refresh=true', async () => {
    const cachedDetail: MailDetail = {
      uid: 10,
      folder: 'INBOX',
      subject: 'Cached',
      from: 'a@example.com',
      to: 'b@example.com',
      sentDate: '2026-12-20T00:00:00Z',
      textBody: 'body',
      htmlBody: '',
      attachments: [],
      seen: true,
      flagged: false,
      isSpam: false,
      hasOneClickUnsubscribe: false,
    };
    queryClient.setQueryData(queryKeys.mailDetail('INBOX', 10), cachedDetail);

    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      sseResponse([
        'event: meta\ndata: {"page":1,"size":50,"totalMessages":0,"totalPages":1,"hasPrevious":false,"hasNext":false,"folderTotalMessages":0}\n\n',
        'event: done\ndata: {}\n\n',
      ])
    );

    const loadFolders = vi.fn(async () => {});
    const { result } = renderHook(() =>
      useMailListStream({
        currentFolder: 'INBOX',
        activeQuery: '',
        activeSince: '3m',
        activeTarget: 'header',
        activeOffset: 0,
        sortOrder: 'arrival',
        activeCondition: 'all',
        setFolders: vi.fn(),
        setCheckedUids: vi.fn(),
        setSortSupported: vi.fn(),
        loadFolders,
        flushPendingSingleActionsRef: { current: async () => {} },
        replenishFromPrefetchRef: { current: (list) => list },
        listScrollRef: { current: null },
        savedListScrollTopRef: { current: 0 },
      })
    );

    await act(async () => {
      await result.current.loadEmails('INBOX', 1, true);
    });

    expect(detailCache.get('INBOX', 10)).toBeUndefined();
    expect(loadFolders).toHaveBeenCalledTimes(1);
  });

  it('受信中にリセットすると、先読み済みのメールを破棄し後続の受信も反映しない', async () => {
    const encoder = new TextEncoder();
    let controller!: ReadableStreamDefaultController<Uint8Array>;
    const stream = new ReadableStream<Uint8Array>({
      start(c) {
        controller = c;
      },
    });
    const sendPrefetch = (uid: number) =>
      controller.enqueue(
        encoder.encode(`event: prefetch\ndata: {"emails":[${JSON.stringify(sampleSummary(uid))}]}\n\n`)
      );
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(stream, { headers: { 'Content-Type': 'text/event-stream' } })
    );

    const { result } = renderHook(() =>
      useMailListStream({
        currentFolder: 'INBOX',
        activeQuery: '',
        activeSince: '3m',
        activeTarget: 'header',
        activeOffset: 0,
        sortOrder: 'arrival',
        activeCondition: 'all',
        setFolders: vi.fn(),
        setCheckedUids: vi.fn(),
        setSortSupported: vi.fn(),
        loadFolders: vi.fn(async () => {}),
        flushPendingSingleActionsRef: { current: async () => {} },
        replenishFromPrefetchRef: { current: (list) => list },
        listScrollRef: { current: null },
        savedListScrollTopRef: { current: 0 },
      })
    );

    let loading!: Promise<void>;
    act(() => {
      loading = result.current.loadEmails('INBOX', 1);
    });
    sendPrefetch(20);
    await waitFor(() => expect(result.current.prefetchedEmailsRef.current).toHaveLength(1));

    act(() => result.current.resetListState());
    expect(result.current.prefetchedEmailsRef.current).toEqual([]);
    expect(result.current.emailsLoading).toBe(false);
    expect(result.current.emailsStreaming).toBe(false);

    await act(async () => {
      sendPrefetch(21);
      controller.close();
      await loading;
    });
    expect(result.current.prefetchedEmailsRef.current).toEqual([]);
  });

  it('検索メタデータ受信時に一覧件数とフォルダー通数を分けて反映し、未読数は既存値を維持する', async () => {
    let folders: FolderInfo[] = [
      { name: 'INBOX', fullName: 'INBOX', holdsMessages: true, messageCount: 100, unreadCount: 15, role: 'INBOX' },
    ];
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      sseResponse([
        'event: meta\ndata: {"page":1,"size":50,"totalMessages":2,"totalPages":1,"hasPrevious":false,"hasNext":false,"folderTotalMessages":100,"folderUnreadMessages":null,"sortSupported":true}\n\n',
        'event: done\ndata: {}\n\n',
      ])
    );

    const { result } = renderHook(() =>
      useMailListStream({
        currentFolder: 'INBOX',
        activeQuery: 'test',
        activeSince: '3m',
        activeTarget: 'header',
        activeOffset: 0,
        sortOrder: 'arrival',
        activeCondition: 'all',
        setFolders: (next) => {
          folders = typeof next === 'function' ? next(folders) : next;
        },
        setCheckedUids: vi.fn(),
        setSortSupported: vi.fn(),
        loadFolders: vi.fn(async () => {}),
        flushPendingSingleActionsRef: { current: async () => {} },
        replenishFromPrefetchRef: { current: (list) => list },
        listScrollRef: { current: null },
        savedListScrollTopRef: { current: 0 },
      })
    );

    await act(async () => {
      await result.current.loadEmails('INBOX', 1);
    });

    expect(result.current.totalMessages).toBe(2);
    expect(folders[0]?.messageCount).toBe(100);
    expect(folders[0]?.unreadCount).toBe(15);
  });

  it('folderUnreadMessages 未指定で既存未読数より小さい folderTotalMessages が届いた場合は未読数を丸める', async () => {
    let folders: FolderInfo[] = [
      { name: 'INBOX', fullName: 'INBOX', holdsMessages: true, messageCount: 10, unreadCount: 8, role: 'INBOX' },
    ];
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      sseResponse([
        'event: meta\ndata: {"page":1,"size":50,"totalMessages":2,"totalPages":1,"hasPrevious":false,"hasNext":false,"folderTotalMessages":5,"sortSupported":true}\n\n',
        'event: done\ndata: {}\n\n',
      ])
    );

    const { result } = renderHook(() =>
      useMailListStream({
        currentFolder: 'INBOX',
        activeQuery: 'test',
        activeSince: '3m',
        activeTarget: 'header',
        activeOffset: 0,
        sortOrder: 'arrival',
        activeCondition: 'all',
        setFolders: (next) => {
          folders = typeof next === 'function' ? next(folders) : next;
        },
        setCheckedUids: vi.fn(),
        setSortSupported: vi.fn(),
        loadFolders: vi.fn(async () => {}),
        flushPendingSingleActionsRef: { current: async () => {} },
        replenishFromPrefetchRef: { current: (list) => list },
        listScrollRef: { current: null },
        savedListScrollTopRef: { current: 0 },
      })
    );

    await act(async () => {
      await result.current.loadEmails('INBOX', 1);
    });

    expect(folders[0]?.messageCount).toBe(5);
    expect(folders[0]?.unreadCount).toBe(5);
  });
});
