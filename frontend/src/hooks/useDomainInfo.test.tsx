import React from 'react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { renderHook, waitFor } from '@testing-library/react';
import { QueryClientProvider } from '@tanstack/react-query';
import { queryClient } from '../api/queryClient';
import type { MailDetail } from '../types/mail';
import { useDomainInfo } from './useDomainInfo';

const wrapper = ({ children }: { children: React.ReactNode }) => (
  <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
);

function createDetail(dmarcStatus: string, domain: string = 'example.com'): MailDetail {
  return {
    uid: 1,
    folder: 'INBOX',
    subject: 'Test',
    from: `user@${domain}`,
    to: 'me@example.org',
    sentDate: '2026-12-20T00:00:00Z',
    textBody: 'hello',
    htmlBody: '',
    attachments: [],
    seen: true,
    flagged: false,
    isSpam: false,
    hasOneClickUnsubscribe: false,
    authResult: {
      authenticated: dmarcStatus === 'pass',
      overallStatus: dmarcStatus === 'pass' ? 'PASS' : 'FAIL',
      dmarc: { status: dmarcStatus, domain },
    },
  };
}

afterEach(() => {
  vi.restoreAllMocks();
  queryClient.clear();
});

describe('useDomainInfo', () => {
  it('fetches domain info once when DMARC passes and caches result for subsequent renders', async () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(
        JSON.stringify({
          domain: 'example.com',
          registrableDomain: 'example.com',
          registrationDate: '2000-01-01',
          domainAgeDays: 9000,
          isNewlyRegistered: false,
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      )
    );

    const detail = createDetail('pass', 'example.com');
    const first = renderHook(() => useDomainInfo(detail, false), { wrapper });

    expect(first.result.current.shouldShowDomainAge).toBe(true);
    await waitFor(() => {
      expect(first.result.current.authDomainInfo?.domain).toBe('example.com');
    });
    expect(fetchSpy).toHaveBeenCalledTimes(1);

    // 2回目は staleTime: Infinity の Query キャッシュを再利用し再通信しない
    const second = renderHook(() => useDomainInfo(detail, false), { wrapper });
    expect(second.result.current.authDomainInfo?.domain).toBe('example.com');
    expect(fetchSpy).toHaveBeenCalledTimes(1);
  });

  it('照会に失敗した結果は使い回さず、次に開いたときに取り直す', async () => {
    const respond = (body: object) =>
      new Response(JSON.stringify({ domain: 'example.com', registrableDomain: 'example.com', ...body }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    const fetchSpy = vi
      .spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(respond({ error: '問い合わせに失敗しました' }))
      .mockResolvedValueOnce(respond({ registrationDate: '2000-01-01' }));

    const detail = createDetail('pass', 'example.com');
    const first = renderHook(() => useDomainInfo(detail, false), { wrapper });
    await waitFor(() => expect(first.result.current.authDomainInfo?.error).toBeTruthy());
    first.unmount();

    const second = renderHook(() => useDomainInfo(detail, false), { wrapper });
    await waitFor(() => expect(second.result.current.authDomainInfo?.registrationDate).toBe('2000-01-01'));
    expect(fetchSpy).toHaveBeenCalledTimes(2);
  });

  it('skips fetching for sent/drafts folders or when DMARC did not pass', () => {
    const fetchSpy = vi.spyOn(globalThis, 'fetch');

    const sentHook = renderHook(() => useDomainInfo(createDetail('pass'), true), { wrapper });
    expect(sentHook.result.current.shouldShowDomainAge).toBe(false);
    expect(sentHook.result.current.authDomainInfo).toBeNull();

    const failHook = renderHook(() => useDomainInfo(createDetail('fail'), false), { wrapper });
    expect(failHook.result.current.shouldShowDomainAge).toBe(false);
    expect(fetchSpy).not.toHaveBeenCalled();
  });
});
