import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, configureApiSession } from './client';
import {
  aiApi,
  authApi,
  batchApi,
  fetchFolderUids,
  saveDraft,
  saveSortRules,
  sendMail,
} from './mailService';

function jsonResponse(body: unknown, status: number = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

afterEach(() => {
  vi.restoreAllMocks();
  configureApiSession({ getActiveAccountId: () => '', onUnauthorized: () => {} });
});

describe('mailService', () => {
  it('authApi.login uses sessionApi without X-Account-Id and does not trigger onUnauthorized on 401', async () => {
    const onUnauthorized = vi.fn();
    configureApiSession({ getActiveAccountId: () => 'acc-99', onUnauthorized });

    const fetchSpy = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse({ error: '認証失敗' }, 401));

    const result = await authApi.login({
      serverId: 'default',
      username: 'user@example.com',
      password: 'wrong',
    });

    expect(result.response.status).toBe(401);
    expect(onUnauthorized).not.toHaveBeenCalled();
    const sentRequest = fetchSpy.mock.calls[0][0] as Request;
    expect(sentRequest.headers.get('X-Account-Id')).toBeNull();
  });

  it('batchApi and aiApi send X-Account-Id and trigger onUnauthorized on 401', async () => {
    const onUnauthorized = vi.fn();
    configureApiSession({ getActiveAccountId: () => 'acc-42', onUnauthorized });

    const fetchSpy = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse({ success: true, count: 2 }))
      .mockResolvedValueOnce(jsonResponse({ error: 'セッション切れ' }, 401));

    const deleteRes = await batchApi.delete('INBOX', [101, 102]);
    expect(deleteRes.response.ok).toBe(true);
    const firstReq = fetchSpy.mock.calls[0][0] as Request;
    expect(firstReq.headers.get('X-Account-Id')).toBe('acc-42');
    expect(firstReq.url).toContain('/api/messages/batch-delete');

    await aiApi.analyze(101, 'INBOX', true);
    expect(onUnauthorized).toHaveBeenCalledTimes(1);
    const secondReq = fetchSpy.mock.calls[1][0] as Request;
    expect(secondReq.url).toContain('/api/messages/101/ai-analysis');
    expect(secondReq.url).toContain('refresh=true');
  });

  it('fetchFolderUids unwraps uids and throws ApiError on failure', async () => {
    vi.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse({ uids: [5, 6, 7], count: 3 }))
      .mockResolvedValueOnce(jsonResponse({ error: 'IMAP error' }, 500));

    await expect(fetchFolderUids('INBOX')).resolves.toEqual([5, 6, 7]);
    await expect(fetchFolderUids('INBOX')).rejects.toThrow(ApiError);
  });

  it('saveSortRules sends PUT payload and returns saved rules', async () => {
    const payload = [
      {
        id: 'r1',
        conditions: [{ field: 'FROM_DOMAIN' as const, value: 'example.com', caseSensitive: false }],
        targetFolder: 'Archive',
        enabled: true,
      },
    ];
    const fetchSpy = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse({ rules: payload, maxRules: 50 }));

    const res = await saveSortRules(payload);
    expect(res.rules).toEqual(payload);
    const req = fetchSpy.mock.calls[0][0] as Request;
    expect(req.method).toBe('PUT');
    expect(req.url).toContain('/api/sort-rules');
  });

  it('sendMail uses JSON without files and FormData with files, and saveDraft surfaces ApiError', async () => {
    configureApiSession({ getActiveAccountId: () => 'acc-1', onUnauthorized: () => {} });
    const fetchSpy = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse({ success: true, savedToSent: true }))
      .mockResolvedValueOnce(jsonResponse({ success: true, savedToSent: true }))
      .mockResolvedValueOnce(jsonResponse({ error: '保存エラー' }, 400));

    const mailReq = {
      to: ['to@example.com'],
      cc: [],
      bcc: [],
      subject: 'Hello',
      textBody: 'Body',
    };

    await sendMail(mailReq);
    expect(fetchSpy.mock.calls[0][1]?.body).toBe(JSON.stringify(mailReq));

    const file = new File(['hello'], 'note.txt', { type: 'text/plain' });
    await sendMail(mailReq, [file]);
    const multipartBody = fetchSpy.mock.calls[1][1]?.body;
    expect(multipartBody).toBeInstanceOf(FormData);
    expect((multipartBody as FormData).getAll('files')).toHaveLength(1);
    expect((multipartBody as FormData).get('payload')).toBeInstanceOf(Blob);

    await expect(saveDraft(mailReq)).rejects.toMatchObject({
      name: 'ApiError',
      message: '保存エラー',
      status: 400,
    });
  });
});
