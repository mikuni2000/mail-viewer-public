import {
  FolderInfo,
  MailSummary,
  MailPageMeta,
  NewMailNotice,
  SearchCondition,
  SendMailRequest,
  SendMailResult,
  DraftSaveResult,
  SortRule,
  SortRuleListResponse,
  SortRuleImportResponse,
  SortRuleTestChunkResult,
  isTrashFolder,
  isSentOrDraftsFolder,
  isSpamFolder,
  isArchiveFolder,
  formatFolderDisplayName,
} from '../types/mail';

import { trackedFetch } from './networkActivity';

/**
 * アクティブアカウントID（X-Account-Id ヘッダー）を自動付与し、通信状態を追跡する fetch ラッパーを生成します。
 */
export function createAuthFetch(getActiveAccountId: () => string) {
  return (input: RequestInfo | URL, init?: RequestInit, label?: string): Promise<Response> => {
    const headers = new Headers(init?.headers);
    const accountId = getActiveAccountId();
    if (accountId) {
      headers.set('X-Account-Id', accountId);
    }
    return trackedFetch(input, { ...init, headers }, label);
  };
}

/**
 * メール一覧・検索ストリーミングAPI (`/api/messages/stream`) のURLを組み立てます。
 */
export function buildMailStreamUrl(params: {
  folder: string;
  page: number;
  refresh?: boolean;
  query?: string;
  since?: string;
  target?: string;
  offset?: number;
  sort?: 'arrival' | 'date' | 'seq';
  condition?: SearchCondition | string;
}): string {
  const {
    folder,
    page,
    refresh = false,
    query = '',
    since = '3m',
    target = 'header',
    offset = 0,
    sort = 'arrival',
    condition = 'all',
  } = params;

  const refreshParam = refresh ? '&refresh=true' : '';
  const sortParam = `&sort=${encodeURIComponent(sort || 'arrival')}`;
  let url = `/api/messages/stream?folder=${encodeURIComponent(folder)}&page=${page}&chunkSize=10${refreshParam}${sortParam}`;

  const isSearch = (query && query.trim() !== '') || (condition && condition !== 'all');
  if (isSearch) {
    url += `&q=${encodeURIComponent(query ? query.trim() : '')}&since=${encodeURIComponent(
      since || '3m'
    )}&target=${encodeURIComponent(target || 'header')}&offset=${offset}&condition=${encodeURIComponent(
      condition || 'all'
    )}`;
  }
  return url;
}

export interface MailStreamCallbacks {
  onMeta: (meta: MailPageMeta) => void;
  onChunk: (emails: MailSummary[], isFirstChunk: boolean) => void;
  onPrefetch: (emails: MailSummary[]) => void;
  onDone: () => void;
  onError: (errorMessage: string) => void;
}

/**
 * `/api/messages/stream` の ReadableStream (SSE) を逐次パースし、イベントハンドラを呼び出します。
 */
export async function consumeMailStreamSse(
  body: ReadableStream<Uint8Array>,
  callbacks: MailStreamCallbacks
): Promise<void> {
  const reader = body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let isFirstChunk = true;

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;

    buffer += decoder.decode(value, { stream: true });
    const parts = buffer.split('\n\n');
    buffer = parts.pop() || '';

    for (const part of parts) {
      const lines = part.split('\n');
      let eventName = 'message';
      let dataStr = '';
      for (const line of lines) {
        if (line.startsWith('event:')) {
          eventName = line.slice(6).trim();
        } else if (line.startsWith('data:')) {
          dataStr = line.slice(5).trim();
        }
      }
      if (!dataStr) continue;

      try {
        const data = JSON.parse(dataStr);
        if (eventName === 'meta') {
          callbacks.onMeta(data as MailPageMeta);
        } else if (eventName === 'chunk') {
          const chunk = data as { chunkIndex: number; emails: MailSummary[] };
          callbacks.onChunk(chunk.emails || [], isFirstChunk);
          if (isFirstChunk) {
            isFirstChunk = false;
          }
        } else if (eventName === 'done') {
          callbacks.onDone();
        } else if (eventName === 'prefetch') {
          const prefetchData = data as { emails?: MailSummary[] };
          if (prefetchData.emails && prefetchData.emails.length > 0) {
            callbacks.onPrefetch(prefetchData.emails);
          }
        } else if (eventName === 'error') {
          callbacks.onError(data.error || 'メール一覧取得エラー');
        }
      } catch (e) {
        console.error('SSE JSON parse error:', e, dataStr);
      }
    }
  }
}

function buildNewMailNotice(
  newMailFolders: FolderInfo[],
  currentFolder: string,
  isInitial: boolean = true
): NewMailNotice | null {
  if (newMailFolders.length === 0) {
    return null;
  }

  const hasCurrentFolder = newMailFolders.some((f) => f.fullName === currentFolder);
  const otherFolders = newMailFolders.filter((f) => f.fullName !== currentFolder);
  return {
    hasCurrentFolder,
    currentFolderDisplayName: formatFolderDisplayName(currentFolder),
    firstOtherFolderName:
      otherFolders.length > 0
        ? formatFolderDisplayName(otherFolders[0].fullName)
        : undefined,
    firstOtherFolderFullName:
      otherFolders.length > 0 ? otherFolders[0].fullName : undefined,
    otherFolderCount: otherFolders.length,
    isInitial,
    folders: newMailFolders.map((folder) => ({
      fullName: folder.fullName,
      displayName: formatFolderDisplayName(folder.fullName, folder.role),
      isCurrent: folder.fullName === currentFolder,
      recentCount: folder.recentCount ?? 0,
    })),
  };
}

/**
 * 初回読み込み時に IMAP の \Recent 件数（recentCount > 0）から新着メールを判定します。
 */
export function evaluateInitialNewMailFromRecent(
  countsData: FolderInfo[],
  currentFolder: string,
  isInitial: boolean = true
): NewMailNotice | null {
  const newMailFolders = countsData.filter(
    (folder) =>
      folder.holdsMessages &&
      (folder.recentCount ?? 0) > 0 &&
      !isTrashFolder(folder.fullName, folder.role) &&
      !isSentOrDraftsFolder(folder.fullName, folder.role) &&
      !isSpamFolder(folder.fullName, folder.role) &&
      !isArchiveFolder(folder.fullName, folder.role)
  );
  return buildNewMailNotice(newMailFolders, currentFolder, isInitial);
}

/**
 * メール送信 API (`/api/messages/send`) を呼び出します。
 */
export async function sendMailApi(
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
  request: SendMailRequest,
  files: File[] = []
): Promise<SendMailResult> {
  const res = await postMailPayload(authFetch, '/api/messages/send', request, files);
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error((data as { error?: string }).error || `送信に失敗しました (${res.status})`);
  }
  return data as SendMailResult;
}

/**
 * 下書き保存 API (`/api/messages/drafts`) を呼び出します。
 */
export async function saveDraftApi(
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
  request: SendMailRequest,
  files: File[] = []
): Promise<DraftSaveResult> {
  const res = await postMailPayload(authFetch, '/api/messages/drafts', request, files);
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error((data as { error?: string }).error || `下書き保存に失敗しました (${res.status})`);
  }
  return data as DraftSaveResult;
}

async function postMailPayload(
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
  url: string,
  request: SendMailRequest,
  files: File[]
): Promise<Response> {
  if (files.length === 0) {
    return authFetch(url, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(request),
    });
  }
  const formData = new FormData();
  formData.append(
    'payload',
    new Blob([JSON.stringify(request)], { type: 'application/json' })
  );
  for (const file of files) {
    formData.append('files', file);
  }
  return authFetch(url, {
    method: 'POST',
    body: formData,
  });
}

/**
 * 振り分けルール一覧を取得します。
 */
export async function fetchSortRulesApi(
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>
): Promise<SortRuleListResponse> {
  const res = await authFetch('/api/sort-rules', { method: 'GET' });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error((data as { error?: string }).error || `ルールの取得に失敗しました (${res.status})`);
  }
  return data as SortRuleListResponse;
}

/**
 * 振り分けルール一覧を保存します。
 */
export async function saveSortRulesApi(
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
  rules: SortRule[]
): Promise<SortRuleListResponse> {
  const res = await authFetch('/api/sort-rules', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ rules }),
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error((data as { error?: string }).error || `ルールの保存に失敗しました (${res.status})`);
  }
  return data as SortRuleListResponse;
}

/**
 * XML ファイルから振り分けルールをインポート（上書き）します。
 */
export async function importSortRulesXmlApi(
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
  file: File
): Promise<SortRuleImportResponse> {
  const formData = new FormData();
  formData.append('file', file);
  const res = await authFetch('/api/sort-rules/import-xml', {
    method: 'POST',
    body: formData,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error((data as { error?: string }).error || `XMLのインポートに失敗しました (${res.status})`);
  }
  return data as SortRuleImportResponse;
}

/**
 * 振り分けルールを XML ファイルとしてエクスポート（Blob取得）します。
 */
export async function exportSortRulesXmlApi(
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
  rules?: SortRule[]
): Promise<Blob> {
  const res = await authFetch('/api/sort-rules/export-xml', {
    method: rules ? 'POST' : 'GET',
    headers: rules ? { 'Content-Type': 'application/json' } : undefined,
    body: rules ? JSON.stringify({ rules }) : undefined,
  });
  if (!res.ok) {
    const data = await res.json().catch(() => ({}));
    throw new Error((data as { error?: string }).error || `XMLのエクスポートに失敗しました (${res.status})`);
  }
  return await res.blob();
}

/**
 * フォルダー内の全メール UID 一覧を取得します。
 */
export async function fetchFolderUidsApi(
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
  folder: string,
  signal?: AbortSignal
): Promise<number[]> {
  const res = await authFetch(`/api/messages/uids?folder=${encodeURIComponent(folder)}`, {
    signal,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error((data as { error?: string }).error || `UID一覧の取得に失敗しました (${res.status})`);
  }
  return Array.isArray((data as { uids?: unknown }).uids)
    ? ((data as { uids: number[] }).uids)
    : [];
}

/**
 * 指定 UID チャンクに対して編集中振り分けルールのドライランテストを実行します。
 */
export async function testSortRulesChunkApi(
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
  folder: string,
  uids: number[],
  rules: SortRule[],
  signal?: AbortSignal
): Promise<SortRuleTestChunkResult> {
  const res = await authFetch('/api/sort-rules/test-chunk', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ folder, uids, rules }),
    signal,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error((data as { error?: string }).error || `振り分けテストに失敗しました (${res.status})`);
  }
  return data as SortRuleTestChunkResult;
}
