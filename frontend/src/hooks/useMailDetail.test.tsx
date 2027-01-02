import { act, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { queryClient } from '../api/queryClient';
import type { MailDetail, MailSummary } from '../types/mail';
import { useMailDetail } from './useMailDetail';
import { useMailSelection } from './useMailSelection';

const emails = [1, 2, 3].map((uid) => ({ uid, subject: `mail ${uid}`, seen: true }) as MailSummary);
const emailsRef = { current: emails };

function useDetailWithSelection() {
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
    emailsRef.current = emails;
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

  it('本文の取得を待つ間に閉じたら、取得せず、読み込み中の表示も残さない', async () => {
    const { result } = renderHook(useDetailWithSelection);
    act(() => result.current.handleListArrowKey('down', false, 1));
    expect(result.current.detailLoading).toBe(true);
    act(() => result.current.clearSelectionState());
    await act(() => vi.advanceTimersByTimeAsync(1000));
    expect(result.current.detailLoading).toBe(false);
    expect(fetchedUids()).toEqual([]);
  });

  it('本文の取得中に閉じたら、後から届いた本文を表示しない', async () => {
    let respond = (_: MailDetail) => {};
    fetchQuery.mockReturnValue(new Promise((resolve) => (respond = resolve)));
    const { result } = renderHook(useDetailWithSelection);
    act(() => result.current.handleMailClick(2));
    act(() => result.current.clearSelectionState());
    await act(async () => respond({ uid: 2, folder: 'INBOX' } as MailDetail));
    expect(result.current.detail).toBeNull();
    expect(result.current.detailLoading).toBe(false);
  });

  it('取得中にフラグを付けたら、応答に入っている古い状態で戻さない', async () => {
    let respond = (_: MailDetail) => {};
    fetchQuery.mockReturnValue(new Promise((resolve) => (respond = resolve)));
    const { result } = renderHook(useDetailWithSelection);
    act(() => result.current.handleMailClick(2));
    emailsRef.current = emails.map((m) => (m.uid === 2 ? { ...m, flagged: true } : m));
    await act(async () => respond({ uid: 2, folder: 'INBOX', flagged: false } as MailDetail));
    expect(result.current.detail?.flagged).toBe(true);
  });
});
