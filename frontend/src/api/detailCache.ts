import { queryClient } from './queryClient';
import { queryKeys } from './queries';
import type { MailDetail } from '../types/mail';

const DETAIL_KEY_PREFIX = queryKeys.mailDetailAll;

/**
 * メール詳細（0ms プリレンダリング用）の TanStack Query キャッシュ操作。
 * 楽観更新（既読・スター・AI 診断サマリ）や削除・移動に伴う無効化はここ経由で行う。
 */
export const detailCache = {
  get(folder: string, uid: number): MailDetail | undefined {
    return queryClient.getQueryData<MailDetail>(queryKeys.mailDetail(folder, uid));
  },

  /** 指定 UID の詳細キャッシュ（folder 指定時はそのフォルダーのみ、未指定時は全フォルダー）へ部分更新を適用する。 */
  patch(uid: number, patch: Partial<MailDetail>, folder?: string): void {
    if (folder) {
      queryClient.setQueryData<MailDetail>(queryKeys.mailDetail(folder, uid), (old) =>
        old ? { ...old, ...patch } : old
      );
      return;
    }
    queryClient.setQueriesData<MailDetail>({ queryKey: DETAIL_KEY_PREFIX }, (old) =>
      old && old.uid === uid ? { ...old, ...patch } : old
    );
  },

  /** すべての詳細キャッシュへ部分更新を適用する。 */
  patchAll(patch: Partial<MailDetail>): void {
    queryClient.setQueriesData<MailDetail>({ queryKey: DETAIL_KEY_PREFIX }, (old) =>
      old ? { ...old, ...patch } : old
    );
  },

  remove(uids: number[]): void {
    const targets = new Set(uids);
    queryClient.removeQueries({
      queryKey: DETAIL_KEY_PREFIX,
      predicate: (query) => targets.has((query.queryKey as readonly unknown[])[2] as number),
    });
  },

  clear(): void {
    queryClient.removeQueries({ queryKey: DETAIL_KEY_PREFIX });
  },
};
