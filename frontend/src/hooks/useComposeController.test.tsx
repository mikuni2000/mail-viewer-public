import { describe, expect, it, vi } from 'vitest';
import { act, renderHook } from '@testing-library/react';
import type { MailDetail } from '../types/mail';
import { useComposeController } from './useComposeController';

const detail: MailDetail = {
  uid: 10,
  folder: 'Drafts',
  subject: '下書き',
  from: 'me@example.com',
  to: 'to@example.com',
  sentDate: '2026-12-20T00:00:00Z',
  textBody: '本文',
  htmlBody: '',
  attachments: [],
  seen: true,
  flagged: false,
  isSpam: false,
  hasOneClickUnsubscribe: false,
};

describe('useComposeController', () => {
  it('does not open a draft for editing until its content is loaded', () => {
    const setToast = vi.fn();
    const { result } = renderHook(() =>
      useComposeController({
        currentUsername: 'me@example.com',
        activeAccountId: 'acc-a',
        accounts: [],
        currentFolder: 'Drafts',
        currentPage: 1,
        folders: [],
        loadEmails: vi.fn(),
        setToast,
      })
    );

    act(() => result.current.openCompose('draft', { ...detail, textBody: '', isPlaceholder: true }));
    expect(result.current.isComposeOpen).toBe(false);
    expect(setToast).toHaveBeenCalledWith(expect.objectContaining({ type: 'warning' }));

    act(() => result.current.openCompose('draft', detail));
    expect(result.current.isComposeOpen).toBe(true);
    expect(result.current.composeInitialData?.textBody).toBe('本文');
  });

  describe('when the account changes while composing', () => {
    const accountA = { id: 'acc-a', serverId: 'default', username: 'a@example.com', authType: 'PASSWORD' };
    const accountB = { ...accountA, id: 'acc-b', username: 'b@example.com' };

    function renderCompose() {
      const base = { currentFolder: 'Drafts', currentPage: 1, folders: [], loadEmails: vi.fn(), setToast: vi.fn() };
      const hook = renderHook((props: Parameters<typeof useComposeController>[0]) => useComposeController(props), {
        initialProps: {
          ...base,
          currentUsername: accountA.username,
          activeAccountId: accountA.id,
          accounts: [accountA, accountB],
        },
      });
      act(() => hook.result.current.openCompose('draft', detail));
      const rerender = (active: typeof accountA | null, accounts: (typeof accountA)[]) =>
        hook.rerender({
          ...base,
          currentUsername: active?.username ?? '',
          activeAccountId: active?.id ?? '',
          accounts,
        });
      return { result: hook.result, rerender };
    }

    it('keeps the account that started composing after switching', () => {
      const { result, rerender } = renderCompose();
      rerender(accountB, [accountA, accountB]);
      expect(result.current.isComposeOpen).toBe(true);
      expect(result.current.composeInitialData).toMatchObject({
        accountId: 'acc-a',
        fromAddress: 'a@example.com',
        draftUid: 10,
      });
    });

    it('closes when the composing account is removed, but survives an expired session', () => {
      const { result, rerender } = renderCompose();
      rerender(null, []);
      expect(result.current.isComposeOpen).toBe(true);
      rerender(accountA, [accountA]);
      expect(result.current.isComposeOpen).toBe(true);
      rerender(accountB, [accountB]);
      expect(result.current.isComposeOpen).toBe(false);
    });
  });
});
