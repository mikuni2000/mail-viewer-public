import { QueryClient } from '@tanstack/react-query';
import { queryKeys } from './queries';

/**
 * アプリ共通の QueryClient。
 * - メールサーバーへの負荷を避けるため、失敗時の自動再試行とフォーカス復帰時の再取得は行わない
 *   （新着確認は `useNewMailPolling` のポーリングが担う）。
 */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      retry: false,
      refetchOnWindowFocus: false,
      staleTime: 0,
      gcTime: 5 * 60 * 1000,
    },
  },
});

/**
 * アカウント切替・ログアウト時にアカウント固有のクエリキャッシュをキャンセルして破棄する。
 * グローバル情報（`domainInfo`, `debugInfo`）は保持する。
 */
export function clearAccountQueries(): void {
  const prefixes = [
    queryKeys.folderCounts,
    queryKeys.quotaAll,
    queryKeys.mailDetailAll,
    queryKeys.mailListAll,
    queryKeys.sortRulesAll,
    queryKeys.loginHistoryAll,
    queryKeys.aiPromptAll,
  ];
  // アクティブな useQuery オブザーバー（useFolderState 等）の保持データをリセットしてから削除する
  void queryClient.resetQueries({ queryKey: queryKeys.folderCounts });
  for (const queryKey of prefixes) {
    void queryClient.cancelQueries({ queryKey });
    queryClient.removeQueries({ queryKey });
  }
}
