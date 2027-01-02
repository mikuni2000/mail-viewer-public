import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  clearNetworkLogs,
  isImapRequest,
  normalizeImapPoolStatus,
  trackedFetch,
  updateNetworkLogImapPool,
  useNetworkLogs,
} from './networkActivity';
import { renderHook, act } from '@testing-library/react';

describe('networkActivity imapPool', () => {
  afterEach(() => {
    clearNetworkLogs();
    vi.restoreAllMocks();
  });

  it('normalizeImapPoolStatus は有効な値のみ正規化する', () => {
    expect(normalizeImapPoolStatus('hit')).toBe('HIT');
    expect(normalizeImapPoolStatus(' MISS ')).toBe('MISS');
    expect(normalizeImapPoolStatus('HIT/MISS')).toBe('HIT/MISS');
    expect(normalizeImapPoolStatus('OFF')).toBeUndefined();
    expect(normalizeImapPoolStatus(null)).toBeUndefined();
  });

  it('isImapRequest はプール情報または URL で IMAP 系通信を判定する', () => {
    expect(isImapRequest({ url: '/api/folders/counts?background=true' })).toBe(true);
    expect(isImapRequest({ url: '/api/quota' })).toBe(true);
    expect(isImapRequest({ url: '/api/messages/stream?folder=INBOX' })).toBe(true);
    expect(isImapRequest({ url: '/api/sort-rules/senders' })).toBe(true);
    expect(isImapRequest({ url: '/api/messages/send' })).toBe(false);
    expect(isImapRequest({ url: '/api/messages/123/ai-analysis' })).toBe(false);
    expect(isImapRequest({ url: '/api/messages/123/ai-analysis', imapPool: 'HIT' })).toBe(true);
    expect(isImapRequest({ url: '/api/debug/info' })).toBe(false);
    expect(isImapRequest({ url: '/api/domain-info?domain=example.com' })).toBe(false);
    expect(isImapRequest({ url: '/api/sort-rules' })).toBe(false);
  });

  it('trackedFetch が X-Imap-Pool ヘッダーを記録し updateNetworkLogImapPool で更新できる', async () => {
    const mockRes = new Response('{}', {
      status: 200,
      headers: { 'X-Imap-Pool': 'MISS' },
    });
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(mockRes);

    const res = await trackedFetch('/api/folders');
    const { result } = renderHook(() => useNetworkLogs());
    expect(result.current).toHaveLength(1);
    expect(result.current[0].imapPool).toBe('MISS');

    act(() => {
      updateNetworkLogImapPool(res, 'HIT');
    });
    expect(result.current[0].imapPool).toBe('HIT');
  });
});
