import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, renderHook } from '@testing-library/react';
import { batchApi } from '../api/mailService';
import { detailCache } from '../api/detailCache';
import { queryClient } from '../api/queryClient';
import { queryKeys } from '../api/queries';
import type { FolderInfo, MailDetail, MailSummary } from '../types/mail';
import { useMailFlagAndSeenActions } from './useMailFlagAndSeenActions';

const sampleSummary = (uid: number, seen: boolean): MailSummary => ({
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

const sampleDetail = (uid: number, seen: boolean, folder = 'INBOX'): MailDetail => ({
  uid,
  folder,
  subject: `Mail ${uid}`,
  from: `sender${uid}@example.com`,
  to: 'me@example.com',
  sentDate: '2026-12-20T00:00:00Z',
  textBody: 'body',
  htmlBody: '',
  attachments: [],
  seen,
  flagged: false,
  isSpam: false,
  hasOneClickUnsubscribe: false,
});

const sampleFolder = (unreadCount: number): FolderInfo => ({
  fullName: 'INBOX',
  name: 'INBOX',
  holdsMessages: true,
  role: 'INBOX',
  messageCount: 10,
  unreadCount,
});

function setupHook() {
  let emails: MailSummary[] = [sampleSummary(1, false), sampleSummary(2, false)];
  let detail: MailDetail | null = sampleDetail(1, false, 'INBOX');
  let folders: FolderInfo[] = [sampleFolder(2)];

  queryClient.setQueryData(queryKeys.mailDetail('INBOX', 1), sampleDetail(1, false, 'INBOX'));
  queryClient.setQueryData(queryKeys.mailDetail('INBOX', 2), sampleDetail(2, false, 'INBOX'));

  const showToast = vi.fn();
  const loadEmails = vi.fn(async () => {});
  const loadFolderCounts = vi.fn(async () => {});
  const callbacksRef = {
    current: {
      loadEmails,
      loadFolderCounts,
    },
  };
  const setEmails: React.Dispatch<React.SetStateAction<MailSummary[]>> = (updater) => {
    emails = typeof updater === 'function' ? updater(emails) : updater;
  };
  const setDetail: React.Dispatch<React.SetStateAction<MailDetail | null>> = (updater) => {
    detail = typeof updater === 'function' ? updater(detail) : updater;
  };
  const setFolders: React.Dispatch<React.SetStateAction<FolderInfo[]>> = (updater) => {
    folders = typeof updater === 'function' ? updater(folders) : updater;
  };

  const rendered = renderHook(
    ({
      currentFolder,
      currentPage,
    }: {
      currentFolder: string;
      currentPage: number;
    }) =>
      useMailFlagAndSeenActions({
        showToast,
        folders,
        setFolders,
        currentFolder,
        currentPage,
        totalMessages: 10,
        checkedUids: new Set([1, 2]),
        emails,
        setEmails,
        detail,
        setDetail,
        callbacksRef,
      }),
    { initialProps: { currentFolder: 'INBOX', currentPage: 1 } }
  );

  return {
    ...rendered,
    showToast,
    loadEmails,
    loadFolderCounts,
    getEmails: () => emails,
    setEmailsDirect: (next: MailSummary[]) => {
      emails = next;
    },
    getDetail: () => detail,
    setDetailDirect: (next: MailDetail | null) => {
      detail = next;
    },
    getFolders: () => folders,
  };
}

afterEach(() => {
  vi.restoreAllMocks();
  queryClient.clear();
});

describe('useMailFlagAndSeenActions.markCheckedAsSeen', () => {
  it('reloads emails and folder counts, restores detail/detailCache, and shows error toast when response is not ok', async () => {
    const errorMsg = '一度に指定できるメール件数は最大500件です（指定: 501件）';
    vi.spyOn(batchApi, 'setSeen').mockResolvedValueOnce({
      data: undefined,
      error: { error: errorMsg },
      response: new Response(JSON.stringify({ error: errorMsg }), { status: 400 }),
    });

    const ctx = setupHook();

    await act(async () => {
      await ctx.result.current.markCheckedAsSeen(true, 'INBOX');
    });

    expect(ctx.getDetail()?.seen).toBe(false);
    expect(detailCache.get('INBOX', 1)?.seen).toBe(false);
    expect(detailCache.get('INBOX', 2)?.seen).toBe(false);
    expect(ctx.loadEmails).toHaveBeenCalledWith('INBOX', 1);
    expect(ctx.loadFolderCounts).toHaveBeenCalledTimes(1);
    expect(ctx.showToast).toHaveBeenCalledWith(errorMsg, 'error');
  });

  it('reloads emails and folder counts, restores detail/detailCache, and shows error toast when request throws', async () => {
    vi.spyOn(batchApi, 'setSeen').mockRejectedValueOnce(new Error('network down'));

    const ctx = setupHook();

    await act(async () => {
      await ctx.result.current.markCheckedAsSeen(true, 'INBOX');
    });

    expect(ctx.getDetail()?.seen).toBe(false);
    expect(detailCache.get('INBOX', 1)?.seen).toBe(false);
    expect(detailCache.get('INBOX', 2)?.seen).toBe(false);
    expect(ctx.loadEmails).toHaveBeenCalledWith('INBOX', 1);
    expect(ctx.loadFolderCounts).toHaveBeenCalledTimes(1);
    expect(ctx.showToast).toHaveBeenCalledWith('既読状態の更新に失敗しました', 'error');
  });

  it('does not overwrite the new folder list/detail/cache when folder changes before failure response arrives', async () => {
    const errorMsg = '既読更新エラー';
    let resolveRequest!: (value: Awaited<ReturnType<typeof batchApi.setSeen>>) => void;
    const pendingPromise = new Promise<Awaited<ReturnType<typeof batchApi.setSeen>>>((resolve) => {
      resolveRequest = resolve;
    });
    vi.spyOn(batchApi, 'setSeen').mockReturnValueOnce(pendingPromise);

    const ctx = setupHook();

    let actionPromise!: Promise<void>;
    act(() => {
      actionPromise = ctx.result.current.markCheckedAsSeen(true, 'INBOX');
    });

    // 応答待ちの間に別フォルダー（Archive）へ切り替え、同じ UID 1（seen: true）を表示する
    ctx.setEmailsDirect([sampleSummary(1, true)]);
    ctx.setDetailDirect(sampleDetail(1, true, 'Archive'));
    queryClient.setQueryData(queryKeys.mailDetail('Archive', 1), sampleDetail(1, true, 'Archive'));
    ctx.rerender({ currentFolder: 'Archive', currentPage: 1 });

    await act(async () => {
      resolveRequest({
        data: undefined,
        error: { error: errorMsg },
        response: new Response(JSON.stringify({ error: errorMsg }), { status: 400 }),
      });
      await actionPromise;
    });

    expect(ctx.loadEmails).not.toHaveBeenCalled();
    expect(ctx.loadFolderCounts).toHaveBeenCalledTimes(1);
    expect(ctx.getEmails().map((e) => e.seen)).toEqual([true]);
    expect(ctx.getDetail()?.folder).toBe('Archive');
    expect(ctx.getDetail()?.seen).toBe(true);
    expect(detailCache.get('Archive', 1)?.seen).toBe(true);
    expect(detailCache.get('INBOX', 1)?.seen).toBe(false);
    expect(ctx.showToast).toHaveBeenCalledWith(errorMsg, 'error');
  });

  it('keeps optimistic updates without reloading or showing toast when response is ok', async () => {
    vi.spyOn(batchApi, 'setSeen').mockResolvedValueOnce({
      data: { success: true, folder: 'INBOX', seen: true, count: 2, uids: [1, 2] },
      error: undefined,
      response: new Response(JSON.stringify({ success: true }), { status: 200 }),
    });

    const ctx = setupHook();

    await act(async () => {
      await ctx.result.current.markCheckedAsSeen(true, 'INBOX');
    });

    expect(ctx.getEmails().map((e) => e.seen)).toEqual([true, true]);
    expect(ctx.getDetail()?.seen).toBe(true);
    expect(detailCache.get('INBOX', 1)?.seen).toBe(true);
    expect(detailCache.get('INBOX', 2)?.seen).toBe(true);
    expect(ctx.getFolders()[0]?.unreadCount).toBe(0);
    expect(ctx.loadEmails).not.toHaveBeenCalled();
    expect(ctx.loadFolderCounts).not.toHaveBeenCalled();
    expect(ctx.showToast).not.toHaveBeenCalled();
  });
});
