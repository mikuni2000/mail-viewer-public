import { act, renderHook } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { MailSummary } from '../types/mail';
import { DISPATCH_STAY_MESSAGE } from './useMailBatchActions';
import { PASSING_DETAIL_FETCH_DELAY_MS } from './useMailDetail';
import { useMailTriage } from './useMailTriage';

const PAGE_SIZE = 2;
const mails = (...uids: number[]) => uids.map((uid) => ({ uid }) as MailSummary);

describe('useMailTriage', () => {
  const emailsRef = { current: [] as MailSummary[] };
  const selectedUidRef = { current: null as number | null };
  const selectEmail = vi.fn((uid: number) => {
    selectedUidRef.current = uid;
  });
  const backToList = vi.fn(() => {
    selectedUidRef.current = null;
  });
  const loadEmails = vi.fn(async () => {});
  const handleDeleteEmails = vi.fn(async () => {});
  const dispatchSingleEmail = vi.fn(() => true);
  const flushPendingSingleActions = vi.fn(async (): Promise<string[] | null> => []);
  const showToast = vi.fn();

  beforeEach(() => {
    vi.resetAllMocks();
    selectEmail.mockImplementation((uid) => {
      selectedUidRef.current = uid;
    });
    backToList.mockImplementation(() => {
      selectedUidRef.current = null;
    });
    dispatchSingleEmail.mockReturnValue(true);
    flushPendingSingleActions.mockResolvedValue([]);
  });

  /** 一覧から消し、続きの補充があればそれを、なければ何も選ばない状態にする */
  const removeFromList = (uid: number, replenished?: number) => {
    const rest = emailsRef.current.filter((m) => m.uid !== uid);
    emailsRef.current = replenished ? [...rest, ...mails(replenished)] : rest;
    selectedUidRef.current = replenished ?? null;
  };

  function setup(
    uids: number[],
    viewing: number,
    { total = uids.length, streaming = false, loading = false } = {}
  ) {
    emailsRef.current = mails(...uids);
    selectedUidRef.current = viewing;
    return renderHook(
      ({ contextKey }) =>
        useMailTriage({
          contextKey,
          currentFolder: 'INBOX',
          currentPage: 1,
          pageSize: PAGE_SIZE,
          totalMessages: total,
          emailsLoading: loading,
          emailsStreaming: streaming,
          emailsRef,
          selectedUidRef,
          selectEmail,
          backToList,
          loadEmails,
          handleDeleteEmails,
          flushPendingSingleActions,
          dispatchSingleEmail,
          showToast,
        }),
      { initialProps: { contextKey: 'a1:INBOX' } }
    );
  }

  it('途中のメールは、一覧から消える処理に次のメールの選択を任せる', async () => {
    const { result } = setup([1, 2, 3], 1);
    await act(() => result.current.triageEmail('dispatch', 1));
    await act(() => result.current.triageEmail('delete', 2));
    expect(dispatchSingleEmail).toHaveBeenCalledWith(1, 'INBOX', {
      closeAtEnd: true,
      silentSuccess: true,
    });
    expect(handleDeleteEmails).toHaveBeenCalledWith([2], 'INBOX', {
      closeAtEnd: true,
      silentSuccess: true,
    });
    expect(selectEmail).not.toHaveBeenCalled();
  });

  it('振り分けても動かないメールは、残したまま次のメールを開く', async () => {
    dispatchSingleEmail.mockReturnValue(false);
    const { result } = setup([1, 2, 3], 1);
    await act(() => result.current.triageEmail('dispatch', 1));
    expect(selectEmail).toHaveBeenCalledWith(2, 'INBOX', true, PASSING_DETAIL_FETCH_DELAY_MS);
  });

  it('次のメールを開いたときだけ、切り替えを知らせる', async () => {
    const onAdvance = vi.fn();
    const { result } = setup([1, 2], 1);
    handleDeleteEmails.mockImplementation(async () => {
      selectedUidRef.current = 2;
    });
    await act(() => result.current.triageEmail('delete', 1, onAdvance));
    expect(onAdvance).toHaveBeenCalledTimes(1);

    await act(() => result.current.triageEmail('skip', 2, onAdvance));
    expect(backToList).toHaveBeenCalled();
    expect(onAdvance).toHaveBeenCalledTimes(1);
  });

  it('ページの最後でスキップすると、次のページの先頭を開く', async () => {
    const { result } = setup([1, 2], 2, { total: 4 });
    loadEmails.mockImplementation(async () => {
      emailsRef.current = mails(3, 4);
    });
    await act(() => result.current.triageEmail('skip', 2));
    expect(loadEmails).toHaveBeenCalledWith('INBOX', 2);
    expect(selectEmail).toHaveBeenCalledWith(3, 'INBOX', true, PASSING_DETAIL_FETCH_DELAY_MS);
  });

  it('次のページを読み込めなかったときは、今のメールのままにする', async () => {
    const { result } = setup([1, 2], 2, { total: 4 });
    await act(() => result.current.triageEmail('skip', 2));
    expect(selectEmail).not.toHaveBeenCalled();
    expect(backToList).not.toHaveBeenCalled();
  });

  it('次のページを待つ間にフォルダーを移ったら、メールを開かない', async () => {
    const { result, rerender } = setup([1, 2], 2, { total: 4 });
    let finishLoading = () => {};
    loadEmails.mockReturnValue(new Promise<void>((resolve) => (finishLoading = resolve)));
    act(() => void result.current.triageEmail('skip', 2));
    rerender({ contextKey: 'a1:Work' });
    await act(async () => {
      emailsRef.current = mails(3, 4);
      finishLoading();
    });
    expect(selectEmail).not.toHaveBeenCalled();
    expect(backToList).not.toHaveBeenCalled();
  });

  it('最後のメールをスキップすると、一覧へ戻って終わりを知らせる', async () => {
    const { result } = setup([2], 2);
    await act(() => result.current.triageEmail('skip', 2));
    expect(loadEmails).not.toHaveBeenCalled();
    expect(backToList).toHaveBeenCalled();
    expect(showToast).toHaveBeenLastCalledWith('最後のメールまで確認しました', 'info');
  });

  it('末尾を削除して次ページから補充されたら、そのメールを開いたままにする', async () => {
    const { result } = setup([1, 2], 2, { total: 3 });
    handleDeleteEmails.mockImplementation(async () => removeFromList(2, 3));
    await act(() => result.current.triageEmail('delete', 2));
    expect(selectedUidRef.current).toBe(3);
    expect(loadEmails).not.toHaveBeenCalled();
    expect(showToast).not.toHaveBeenCalled();
  });

  it('補充できなくても続きが残っていれば、今のページを読み直して未見のメールを開く', async () => {
    const { result } = setup([1, 2], 2, { total: 3 });
    handleDeleteEmails.mockImplementation(async () => removeFromList(2));
    loadEmails.mockImplementation(async () => {
      emailsRef.current = mails(1, 3);
    });
    await act(() => result.current.triageEmail('delete', 2));
    expect(loadEmails).toHaveBeenCalledWith('INBOX', 1);
    expect(selectEmail).toHaveBeenCalledWith(3, 'INBOX', true, PASSING_DETAIL_FETCH_DELAY_MS);
  });

  it('最後のメールでは、待機中の操作も送り、結果と終わりをまとめて知らせる', async () => {
    const { result } = setup([1, 2], 2);
    dispatchSingleEmail.mockImplementation(() => {
      removeFromList(2);
      return true;
    });
    flushPendingSingleActions.mockResolvedValue(['削除の結果', '振り分けの結果']);
    await act(() => result.current.triageEmail('dispatch', 2));
    expect(showToast.mock.calls).toEqual([
      ['削除の結果。振り分けの結果。最後のメールまで確認しました', 'info'],
    ]);
  });

  it('最後のメールの送信を待つ間にフォルダーを移ったら、終わりを知らせない', async () => {
    const { result, rerender } = setup([2], 2);
    handleDeleteEmails.mockImplementation(async () => removeFromList(2));
    let finishSending = (_: string[]) => {};
    flushPendingSingleActions.mockReturnValue(new Promise((resolve) => (finishSending = resolve)));
    act(() => void result.current.triageEmail('delete', 2));
    rerender({ contextKey: 'a1:Work' });
    await act(async () => finishSending(['削除の結果']));
    expect(showToast).not.toHaveBeenCalled();
  });

  it('最後のメールが振り分けても動かないときは、一覧へ戻って理由と終わりを知らせる', async () => {
    dispatchSingleEmail.mockReturnValue(false);
    const { result } = setup([1, 2], 2);
    await act(() => result.current.triageEmail('dispatch', 2));
    expect(backToList).toHaveBeenCalled();
    expect(showToast).toHaveBeenLastCalledWith(
      `${DISPATCH_STAY_MESSAGE}。最後のメールまで確認しました`,
      'info'
    );
  });

  it('最後のメールの処理に失敗したら、終わりを知らせず失敗の表示を残す', async () => {
    const { result } = setup([1, 2], 2);
    handleDeleteEmails.mockImplementation(async () => removeFromList(2));
    flushPendingSingleActions.mockResolvedValue(null);
    await act(() => result.current.triageEmail('delete', 2));
    expect(showToast).not.toHaveBeenCalled();
  });

  it.each([{ streaming: true }, { loading: true }])(
    '一覧の取得中は、末尾のメールを処理しない: %o',
    async (state) => {
      const { result } = setup([1, 2], 2, state);
      await act(() => result.current.triageEmail('delete', 2));
      expect(handleDeleteEmails).not.toHaveBeenCalled();
    }
  );
});
