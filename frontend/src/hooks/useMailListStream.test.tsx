import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, renderHook, waitFor } from '@testing-library/react';
import { queryClient } from '../api/queryClient';
import { queryKeys } from '../api/queries';
import { detailCache } from '../api/detailCache';
import type { MailDetail, MailSummary } from '../types/mail';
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
        clearDetailFetchTimer: vi.fn(),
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
        clearDetailFetchTimer: vi.fn(),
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
        clearDetailFetchTimer: vi.fn(),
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
});
