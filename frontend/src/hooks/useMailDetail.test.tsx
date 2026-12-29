import { act, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { queryClient } from '../api/queryClient';
import type { MailSummary } from '../types/mail';
import { useMailDetail } from './useMailDetail';
import { useMailSelection } from './useMailSelection';

const emails = [1, 2, 3].map((uid) => ({ uid, subject: `mail ${uid}`, seen: true }) as MailSummary);

function useDetailWithSelection() {
  const emailsRef = { current: emails };
  const detail = useMailDetail({
    singlePaneActive: false,
    currentFolder: 'INBOX',
    folders: [],
    setFolders: vi.fn(),
    emailsRef,
    setEmails: vi.fn(),
    prefetchedEmailsRef: { current: [] },
    setCheckedUids: vi.fn(),
    setContextMenuPos: vi.fn(),
    inFlightMovePromisesRef: { current: new Set() },
  });
  const selection = useMailSelection({
    emails,
    emailsRef,
    selectedUidRef: detail.selectedUidRef,
    setSelectedUid: detail.setSelectedUid,
    currentFolder: 'INBOX',
    selectEmail: detail.selectEmail,
  });
  return { ...detail, ...selection };
}

describe('メール選択時の本文取得', () => {
  const fetchQuery = vi.spyOn(queryClient, 'fetchQuery');
  const fetchedUids = () => fetchQuery.mock.calls.map(([query]) => query.queryKey?.at(-1));

  beforeEach(() => {
    vi.useFakeTimers();
    fetchQuery.mockReset().mockReturnValue(new Promise(() => {}));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('クリックではすぐに取得する', () => {
    const { result } = renderHook(useDetailWithSelection);
    act(() => result.current.handleMailClick(2));
    expect(fetchedUids()).toEqual([2]);
  });

  it('キー操作では少し待って取得し、続けて移動した途中のメールは取得しない', async () => {
    const { result } = renderHook(useDetailWithSelection);
    for (let i = 0; i < 3; i++) {
      act(() => result.current.handleListArrowKey('down', false, 1));
      await act(() => vi.advanceTimersByTimeAsync(100));
    }
    expect(fetchedUids()).toEqual([]);

    await act(() => vi.advanceTimersByTimeAsync(100));
    expect(fetchedUids()).toEqual([3]);
  });
});
