import { act, renderHook } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { useSingleActionQueue, type SingleAction } from './useSingleActionQueue';

describe('useSingleActionQueue', () => {
  const showToast = vi.fn();
  const onSent = vi.fn();
  const onError = vi.fn();
  const send = vi.fn<SingleAction['send']>();
  const action = (key: string): SingleAction => ({ key, folder: 'INBOX', send });

  beforeEach(() => {
    vi.useFakeTimers();
    vi.resetAllMocks();
    send.mockImplementation(async (uids) => ({ message: `${uids.length}通`, type: 'success' }));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  const setup = () =>
    renderHook(() =>
      useSingleActionQueue({ showToast, trackMovePromise: (p) => p, onSent, onError })
    ).result.current;

  it('同じキーの操作は、少し待って 1 回にまとめて送る', async () => {
    const queue = setup();
    act(() => queue.enqueueSingleAction(action('delete'), 1, true));
    await act(() => vi.advanceTimersByTimeAsync(300));
    act(() => queue.enqueueSingleAction(action('delete'), 2, false));
    await act(() => vi.advanceTimersByTimeAsync(300));
    expect(send).not.toHaveBeenCalled();

    await act(() => vi.advanceTimersByTimeAsync(300));
    expect(send.mock.calls).toEqual([[[1, 2], new Set([1])]]);
    expect(showToast).toHaveBeenCalledWith('2通', 'success');
    expect(onSent).toHaveBeenCalledWith('INBOX');
  });

  it('待機中の操作をすべて送り、結果の文を返す。同じ操作は二度送らない', async () => {
    const queue = setup();
    act(() => queue.enqueueSingleAction(action('delete'), 1, false));
    act(() => queue.enqueueSingleAction(action('dispatch'), 2, false));
    await act(async () => {
      expect(await queue.flushPendingSingleActions()).toEqual(['1通', '1通']);
    });
    await act(() => vi.advanceTimersByTimeAsync(1000));
    expect(send).toHaveBeenCalledTimes(2);
  });

  it('失敗したら知らせて一覧を戻し、補充はしない', async () => {
    send.mockRejectedValue(new Error('失敗'));
    const queue = setup();
    act(() => queue.enqueueSingleAction(action('move'), 1, false));
    await act(() => vi.advanceTimersByTimeAsync(600));
    expect(showToast).toHaveBeenCalledWith('失敗', 'error');
    expect(onError).toHaveBeenCalledWith('INBOX');
    expect(onSent).not.toHaveBeenCalled();
  });

  it('silentSuccess が true の成功ではトーストを出さず、結果の文は返す', async () => {
    const queue = setup();
    act(() => queue.enqueueSingleAction(action('delete'), 1, false, true));
    await act(async () => {
      expect(await queue.flushPendingSingleActions()).toEqual(['1通']);
    });
    expect(showToast).not.toHaveBeenCalled();
  });

  it('silentSuccess が true でも、info や失敗のときはトーストを出す', async () => {
    send.mockResolvedValueOnce({ message: '未移動', type: 'info' });
    const queue = setup();
    act(() => queue.enqueueSingleAction(action('dispatch'), 1, false, true));
    await act(() => vi.advanceTimersByTimeAsync(600));
    expect(showToast).toHaveBeenCalledWith('未移動', 'info');

    send.mockRejectedValueOnce(new Error('失敗'));
    act(() => queue.enqueueSingleAction(action('delete'), 2, false, true));
    await act(() => vi.advanceTimersByTimeAsync(600));
    expect(showToast).toHaveBeenCalledWith('失敗', 'error');
  });

  it('同じキーに通知が必要な操作が混ざったら成功トーストを出す', async () => {
    const queue = setup();
    act(() => queue.enqueueSingleAction(action('delete'), 1, false, true));
    act(() => queue.enqueueSingleAction(action('delete'), 2, false, false));
    await act(() => vi.advanceTimersByTimeAsync(600));
    expect(showToast).toHaveBeenCalledWith('2通', 'success');
  });
});
