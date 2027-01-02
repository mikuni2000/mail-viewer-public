import { queryOptions } from '@tanstack/react-query';
import { api, unwrap, withLabel } from './client';
import { aiApi, fetchSortRules } from './mailService';
import type { FolderInfo, MailDetail, MailPageMeta, MailSummary } from '../types/mail';
import { readJsonLine } from '../utils/jsonLine';

export interface MailListQueryKeyParams {
  folder: string;
  page: number;
  query: string;
  since: string;
  target: string;
  offset: number;
  sort: string;
  condition: string;
}

export interface MailListSnapshot {
  emails: MailSummary[];
  meta: MailPageMeta | null;
}

/**
 * サーバー状態の取得 (GET) を TanStack Query のクエリ定義として一元管理する。
 * キャッシュキーもここに集約し、無効化・先読みは `queryClient` 経由で行う。
 */
export const queryKeys = {
  folderCounts: ['folders', 'counts'] as const,
  quotaAll: ['quota'] as const,
  quota: (accountId: string) => ['quota', accountId] as const,
  loginHistoryAll: ['login-history'] as const,
  loginHistory: (accountId: string) => ['login-history', accountId] as const,
  sortRulesAll: ['sort-rules'] as const,
  sortRules: () => ['sort-rules'] as const,
  domainInfo: (domain: string) => ['domain-info', domain] as const,
  debugInfo: ['debug-info'] as const,
  mailDetailAll: ['mail-detail'] as const,
  mailDetail: (folder: string, uid: number) => ['mail-detail', folder, uid] as const,
  mailListAll: ['mail-list'] as const,
  mailList: (params: MailListQueryKeyParams) => ['mail-list', params] as const,
  aiPromptAll: ['ai-prompt'] as const,
  aiPrompt: (folder: string, uid: number) => ['ai-prompt', folder, uid] as const,
};

export const folderCountsQuery = (label?: string, background: boolean = false) =>
  queryOptions({
    queryKey: queryKeys.folderCounts,
    queryFn: async (): Promise<FolderInfo[]> =>
      unwrap(
        await api.GET('/api/folders/counts', {
          ...(label ? withLabel(label) : {}),
          ...(background ? { params: { query: { background: true } } } : {}),
        }),
        'フォルダー情報の取得に失敗しました'
      ) as FolderInfo[],
  });

export const quotaQuery = (accountId: string) =>
  queryOptions({
    queryKey: queryKeys.quota(accountId),
    queryFn: async () => unwrap(await api.GET('/api/quota'), '容量の取得に失敗しました'),
  });

export const loginHistoryQuery = (accountId: string) =>
  queryOptions({
    queryKey: queryKeys.loginHistory(accountId),
    queryFn: async () => unwrap(await api.GET('/api/login-history'), '取得に失敗しました'),
  });

export const sortRulesQuery = () =>
  queryOptions({
    queryKey: queryKeys.sortRules(),
    queryFn: fetchSortRules,
  });

/** 送信元ドメインの登録情報 (RDAP / WHOIS)。登録日は変化しないため無期限にキャッシュする（照会の失敗は除く）。 */
export const domainInfoQuery = (domain: string) =>
  queryOptions({
    queryKey: queryKeys.domainInfo(domain),
    queryFn: async () =>
      unwrap(
        await api.GET('/api/domain-info', { params: { query: { domain } } }),
        'ドメイン情報の取得に失敗しました'
      ),
    staleTime: (query) => (query.state.data?.error ? 0 : Infinity),
  });

/**
 * メール詳細。取得（IMAP FETCH）した時点でサーバー側で既読になるため、キャッシュ上も既読として保持する。
 * 一覧選択時の 0ms 表示のため、一定時間（gcTime）キャッシュを保持する。
 */
export const mailDetailQuery = (folder: string, uid: number) =>
  queryOptions({
    queryKey: queryKeys.mailDetail(folder, uid),
    queryFn: async (): Promise<MailDetail> => {
      const body = unwrap(
        await api.GET('/api/messages/{uid}', {
          params: { path: { uid }, query: { folder } },
          parseAs: 'stream',
        }),
        'メール詳細の取得に失敗しました'
      );
      const data = await readJsonLine<MailDetail>(body);
      return { ...data, seen: true };
    },
    gcTime: 10 * 60 * 1000,
  });

export const aiPromptQuery = (folder: string, uid: number) =>
  queryOptions({
    queryKey: queryKeys.aiPrompt(folder, uid),
    queryFn: async () =>
      unwrap(await aiApi.promptPreview(uid, folder), 'プロンプトの取得に失敗しました'),
  });

export const debugInfoQuery = () =>
  queryOptions({
    queryKey: queryKeys.debugInfo,
    queryFn: async () => unwrap(await api.GET('/api/debug/info'), 'サーバー情報の取得に失敗しました'),
  });
