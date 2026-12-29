import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  clearNetworkLogs,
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
