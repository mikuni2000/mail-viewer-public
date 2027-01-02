import type { components } from './schema';
import type { DispatchOptions } from '../utils/dispatchOptions';
import { api, ApiError, apiErrorMessage, authFetch, sessionApi, unwrap, withLabel } from './client';
import type {
  DraftSaveResult,
  MailDetail,
  SendMailRequest,
  SendMailResult,
  SortRule,
  SortRuleImportResponse,
  SortRuleListResponse,
  SortRuleSendersResponse,
} from '../types/mail';

type BatchBody = components['schemas']['BatchMessageRequest'];

/**
 * 認証・アカウント管理 API 群（`sessionApi` 経由で `X-Account-Id` や 401 モーダルを発火させない）。
 */
export const authApi = {
  getStatus: () => sessionApi.GET('/api/status'),

  login: (body: components['schemas']['LoginRequest']) => sessionApi.POST('/api/login', { body }),

  logout: () => sessionApi.POST('/api/logout'),

  switchAccount: (accountId: string) =>
    sessionApi.POST('/api/accounts/switch', { body: { accountId } }),

  removeAccount: (accountId: string) =>
    sessionApi.DELETE('/api/accounts/{accountId}', { params: { path: { accountId } } }),
};

/**
 * メッセージ一括操作 API 群。
 * 戻り値は openapi-fetch の結果（`data` / `error` / `response`）をそのまま返し、
 * 部分失敗の扱い（`response.ok` による判定）は呼び出し側に委ねる。
 */
export const batchApi = {
  delete: (folder: string, uids: number[]) =>
    api.POST('/api/messages/batch-delete', { body: { folder, uids } satisfies BatchBody }),

  move: (folder: string, targetFolder: string, uids: number[]) =>
    api.POST('/api/messages/batch-move', {
      body: { folder, targetFolder, uids } satisfies BatchBody,
    }),

  dispatch: (folder: string, uids: number[], options: DispatchOptions) =>
    api.POST('/api/messages/batch-dispatch', {
      body: { folder, uids, ...options } satisfies BatchBody,
    }),

  setFlagged: (folder: string, uids: number[], flagged: boolean) =>
    api.POST('/api/messages/batch-flagged', {
      body: { folder, uids, flagged } satisfies BatchBody,
    }),

  setSeen: (folder: string, seen: boolean, target: { uids: number[] } | { all: true }) =>
    api.POST('/api/messages/batch-seen', {
      body: { folder, seen, ...target } satisfies BatchBody,
    }),
};

/**
 * フォルダー操作 API 群（作成・名前変更・削除・EML 取り込み）。
 */
export const folderApi = {
  create: (name: string) => api.POST('/api/folders', { body: { name } }),

  rename: (oldName: string, newName: string) =>
    api.POST('/api/folders/rename', { body: { oldName, newName } }),

  remove: (folder: string) => api.DELETE('/api/folders', { params: { query: { folder } } }),

  appendEml: (folder: string, file: File) =>
    api.POST('/api/folders/append-eml', {
      params: { query: { folder } },
      body: { file: file as unknown as string },
      bodySerializer: () => {
        const formData = new FormData();
        formData.append('folder', folder);
        formData.append('file', file);
        return formData;
      },
    }),
};

/**
 * 全メール UID 一覧を取得します。
 */
export async function fetchFolderUids(folder: string, signal?: AbortSignal): Promise<number[]> {
  const result = await api.GET('/api/messages/uids', { params: { query: { folder } }, signal });
  return unwrap(result, 'UID一覧の取得に失敗しました').uids ?? [];
}

/** 指定したメールの差出人をフルアドレスごとに数えます。 */
export async function countSortRuleSenders(
  folder: string,
  uids: number[],
  signal?: AbortSignal
): Promise<SortRuleSendersResponse> {
  const result = await api.POST('/api/sort-rules/senders', { body: { folder, uids }, signal });
  return unwrap(result, '差出人の取得に失敗しました');
}

export async function fetchSortRules(): Promise<SortRuleListResponse> {
  return unwrap(await api.GET('/api/sort-rules'), '振り分け設定の取得に失敗しました');
}

export async function saveSortRules(rules: SortRule[]): Promise<SortRuleListResponse> {
  return unwrap(await api.PUT('/api/sort-rules', { body: { rules } }), '振り分け設定の保存に失敗しました');
}

export async function importSortRulesXml(file: File): Promise<SortRuleImportResponse> {
  const result = await api.POST('/api/sort-rules/import-xml', {
    body: { file: file as unknown as string },
    bodySerializer: () => {
      const formData = new FormData();
      formData.append('file', file);
      return formData;
    },
  });
  return unwrap(result, 'XMLの読み込みに失敗しました');
}

/**
 * 振り分け設定を XML ファイルとして書き出します。
 * `rules` を渡すと編集中（未保存）の設定を、省略すると保存済みの設定を出力します。
 */
export async function exportSortRulesXml(rules?: SortRule[]): Promise<Blob> {
  const result = rules
    ? await api.POST('/api/sort-rules/export-xml', { body: { rules }, parseAs: 'blob' })
    : await api.GET('/api/sort-rules/export-xml', { parseAs: 'blob' });
  if (!result.response.ok) {
    throw new ApiError(
      apiErrorMessage(result.error, 'XMLの書き出しに失敗しました', result.response.status),
      result.response.status
    );
  }
  return result.data as Blob;
}

/** アカウント切り替え後も、作成を始めたアカウントで処理するためのヘッダー。 */
function accountHeaders(accountId?: string): Record<string, string> {
  return accountId ? { 'X-Account-Id': accountId } : {};
}

async function postMailPayload(
  url: string,
  request: SendMailRequest,
  files: File[],
  failureMessage: string,
  accountId?: string
): Promise<unknown> {
  // 添付ありの場合は JSON を `payload` パートに格納した multipart で送るため、型付きクライアントではなく生の fetch を使う
  const init: RequestInit =
    files.length === 0
      ? {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', ...accountHeaders(accountId) },
          body: JSON.stringify(request),
        }
      : {
          method: 'POST',
          headers: accountHeaders(accountId),
          body: (() => {
            const formData = new FormData();
            formData.append(
              'payload',
              new Blob([JSON.stringify(request)], { type: 'application/json' })
            );
            for (const file of files) {
              formData.append('files', file);
            }
            return formData;
          })(),
        };
  const res = await authFetch(url, init);
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new ApiError(apiErrorMessage(data, failureMessage, res.status), res.status);
  }
  return data;
}

/** メール送信 API (`/api/messages/send`) を呼び出します。 */
export async function sendMail(
  request: SendMailRequest,
  files: File[] = [],
  accountId?: string
): Promise<SendMailResult> {
  return (await postMailPayload('/api/messages/send', request, files, '送信に失敗しました', accountId)) as SendMailResult;
}

/** 下書き保存 API (`/api/messages/drafts`) を呼び出します。 */
export async function saveDraft(
  request: SendMailRequest,
  files: File[] = [],
  accountId?: string
): Promise<DraftSaveResult> {
  return (await postMailPayload('/api/messages/drafts', request, files, '下書き保存に失敗しました', accountId)) as DraftSaveResult;
}

/**
 * 下書きの編集・転送で引き継ぐ添付ファイルを取得します。
 * 気付かないまま添付が欠けるのを防ぐため、1 件でも取得できなければ全体を失敗として扱います。
 */
export async function fetchSourceAttachments(
  uid: number,
  folder: string,
  attachments: MailDetail['attachments'],
  accountId?: string
): Promise<File[]> {
  const files: File[] = [];
  // IMAP の同時接続数を抑えるため順番に取得する
  for (const att of attachments) {
    const res = await authFetch(
      `/api/messages/${uid}/attachments/${att.index}?folder=${encodeURIComponent(folder)}`,
      { headers: accountHeaders(accountId) },
      '添付ファイルを取得中...'
    );
    if (!res.ok) {
      throw new ApiError(`添付ファイルの取得に失敗しました (${res.status})`, res.status);
    }
    const blob = await res.blob();
    files.push(new File([blob], att.fileName || 'attachment', { type: att.contentType || blob.type }));
  }
  return files;
}

/** ログ上のラベル付きで AI 診断を実行します。 */
export const aiApi = {
  analyze: (uid: number, folder: string, refresh: boolean) =>
    api.POST('/api/messages/{uid}/ai-analysis', {
      params: { path: { uid }, query: { folder, refresh } },
      ...withLabel(refresh ? 'AI 再診断' : 'AI 診断'),
    }),

  promptPreview: (uid: number, folder: string) =>
    api.GET('/api/messages/{uid}/ai-analysis/prompt', {
      params: { path: { uid }, query: { folder } },
      ...withLabel('AI プロンプト確認'),
    }),
};
