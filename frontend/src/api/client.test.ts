import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, apiErrorMessage, authFetch, configureApiSession, unwrap } from './client';
import { detailCache } from './detailCache';
import { clearAccountQueries, queryClient } from './queryClient';
import { queryKeys } from './queries';
import type { MailDetail } from '../types/mail';

function createSampleDetail(uid: number, folder: string = 'INBOX'): MailDetail {
  return {
    uid,
    folder,
    subject: `Subject ${uid}`,
    from: 'sender@example.com',
    to: 'me@example.com',
    sentDate: '2026-12-24T00:00:00Z',
    textBody: 'body',
    htmlBody: '',
    attachments: [],
    seen: false,
    flagged: false,
    isSpam: false,
    hasOneClickUnsubscribe: false,
  };
}

afterEach(() => {
  vi.restoreAllMocks();
  configureApiSession({ getActiveAccountId: () => '', onUnauthorized: () => {} });
  queryClient.clear();
});

describe('api client helpers', () => {
  it('apiErrorMessage prefers error body message and falls back with optional status', () => {
    expect(apiErrorMessage({ error: '認証エラー' }, '失敗', 401)).toBe('認証エラー');
    expect(apiErrorMessage({}, '失敗', 500)).toBe('失敗 (500)');
    expect(apiErrorMessage(undefined, '失敗')).toBe('失敗');
  });

  it('unwrap returns data on success and throws ApiError on error', () => {
    const okRes = new Response('{}', { status: 200 });
    expect(unwrap({ data: { ok: true }, response: okRes }, '失敗')).toEqual({ ok: true });

    const errRes = new Response('{}', { status: 404 });
    expect(() =>
      unwrap({ error: { error: '見つかりません' }, response: errRes }, '失敗')
    ).toThrow(ApiError);
    try {
      unwrap({ error: { error: '見つかりません' }, response: errRes }, '失敗');
    } catch (err) {
      expect(err).toBeInstanceOf(ApiError);
      expect((err as ApiError).message).toBe('見つかりません');
      expect((err as ApiError).status).toBe(404);
    }
  });

  it('authFetch injects X-Account-Id for string URL and Request input and triggers onUnauthorized on 401', async () => {
    const onUnauthorized = vi.fn();
    configureApiSession({
      getActiveAccountId: () => 'acc-123',
      onUnauthorized,
    });

    const fetchSpy = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(new Response('ok', { status: 200 }))
      .mockResolvedValueOnce(new Response('unauth', { status: 401 }));

    await authFetch('/api/folders/counts');
    const firstHeaders = fetchSpy.mock.calls[0][1]?.headers as Headers;
    expect(firstHeaders.get('X-Account-Id')).toBe('acc-123');
    expect(onUnauthorized).not.toHaveBeenCalled();

    const req = new Request('http://localhost/api/messages/1');
    await authFetch(req);
    expect(req.headers.get('X-Account-Id')).toBe('acc-123');
    expect(onUnauthorized).toHaveBeenCalledTimes(1);
  });
});

describe('detailCache and clearAccountQueries', () => {
  it('patches, removes, and clears cached mail details', () => {
    queryClient.setQueryData(queryKeys.mailDetail('INBOX', 1), createSampleDetail(1, 'INBOX'));
    queryClient.setQueryData(queryKeys.mailDetail('INBOX', 2), createSampleDetail(2, 'INBOX'));

    detailCache.patch(1, { flagged: true });
    expect(detailCache.get('INBOX', 1)?.flagged).toBe(true);
    expect(detailCache.get('INBOX', 2)?.flagged).toBe(false);

    detailCache.patchAll({ seen: true });
    expect(detailCache.get('INBOX', 1)?.seen).toBe(true);
    expect(detailCache.get('INBOX', 2)?.seen).toBe(true);

    detailCache.remove([1]);
    expect(detailCache.get('INBOX', 1)).toBeUndefined();
    expect(detailCache.get('INBOX', 2)).toBeDefined();

    detailCache.clear();
    expect(detailCache.get('INBOX', 2)).toBeUndefined();
  });

  it('clearAccountQueries purges account-scoped queries while keeping global caches', () => {
    queryClient.setQueryData(queryKeys.folderCounts, []);
    queryClient.setQueryData(queryKeys.quota('acc-1'), {
      supported: true,
      usageKb: 10,
      limitKb: 100,
      usagePercent: 10,
    });
    queryClient.setQueryData(queryKeys.mailDetail('INBOX', 1), createSampleDetail(1));
    queryClient.setQueryData(queryKeys.sortRules(), { rules: [], maxRules: 50 });
    queryClient.setQueryData(queryKeys.loginHistory('acc-1'), { activeAccount: null, appUser: null });
    queryClient.setQueryData(queryKeys.aiPrompt('INBOX', 1), {
      promptVersion: 'v1',
      systemPrompt: 'sys',
      userPrompt: 'usr',
    });
    queryClient.setQueryData(queryKeys.domainInfo('example.com'), { domain: 'example.com' });
    queryClient.setQueryData(queryKeys.debugInfo, { env: {}, sections: [] });

    clearAccountQueries();

    expect(queryClient.getQueryData(queryKeys.folderCounts)).toBeUndefined();
    expect(queryClient.getQueryData(queryKeys.quota('acc-1'))).toBeUndefined();
    expect(queryClient.getQueryData(queryKeys.mailDetail('INBOX', 1))).toBeUndefined();
    expect(queryClient.getQueryData(queryKeys.sortRules())).toBeUndefined();
    expect(queryClient.getQueryData(queryKeys.loginHistory('acc-1'))).toBeUndefined();
    expect(queryClient.getQueryData(queryKeys.aiPrompt('INBOX', 1))).toBeUndefined();
    expect(queryClient.getQueryData(queryKeys.domainInfo('example.com'))).toEqual({
      domain: 'example.com',
    });
    expect(queryClient.getQueryData(queryKeys.debugInfo)).toEqual({ env: {}, sections: [] });
  });
});
