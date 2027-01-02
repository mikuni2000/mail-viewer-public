import { useSyncExternalStore } from 'react';

export type ImapPoolStatus = 'HIT' | 'MISS' | 'HIT/MISS';

export interface NetworkLogEntry {
  id: number;
  startedAt: string;
  method: string;
  url: string;
  label: string;
  state: 'pending' | 'success' | 'error';
  status: number | string;
  durationMs: number | null;
  imapPool?: ImapPoolStatus;
}

export function normalizeImapPoolStatus(raw: string | null | undefined): ImapPoolStatus | undefined {
  if (!raw) return undefined;
  const upper = raw.trim().toUpperCase();
  if (upper === 'HIT' || upper === 'MISS' || upper === 'HIT/MISS') {
    return upper;
  }
  return undefined;
}

/**
 * 通信ログのエントリが IMAP 系の通信かどうかを判定します。
 */
export function isImapRequest(entry: Pick<NetworkLogEntry, 'url' | 'imapPool'>): boolean {
  if (entry.imapPool) return true;
  const path = entry.url.split('?')[0];
  if (path === '/api/folders' || path.startsWith('/api/folders/')) return true;
  if (path === '/api/quota') return true;
  if (path === '/api/sort-rules/senders') return true;
  if (path === '/api/messages' || path.startsWith('/api/messages/')) {
    if (path === '/api/messages/send' || path.includes('/ai-analysis')) {
      return false;
    }
    return true;
  }
  return false;
}

interface ActiveRequest {
  id: number;
  label: string;
}

const MAX_LOG_ENTRIES = 100;
const SESSION_STORAGE_KEY = 'mail_viewer_network_logs_v1';
const EMPTY_LOGS: NetworkLogEntry[] = [];

let nextRequestId = 1;
let activeRequests: ActiveRequest[] = [];
let logEntries: NetworkLogEntry[] = loadInitialLogs();
const listeners = new Set<() => void>();
const responseLogIds = new WeakMap<Response, number>();

function loadInitialLogs(): NetworkLogEntry[] {
  if (typeof window === 'undefined') return [];
  try {
    const raw = window.sessionStorage.getItem(SESSION_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const sanitized: NetworkLogEntry[] = parsed
      .filter((item): item is NetworkLogEntry => Boolean(item && typeof item === 'object' && typeof item.url === 'string'))
      .slice(-MAX_LOG_ENTRIES)
      .map((item, idx) => ({
        id: typeof item.id === 'number' ? item.id : idx + 1,
        startedAt: typeof item.startedAt === 'string' ? item.startedAt : '',
        method: typeof item.method === 'string' ? item.method : 'GET',
        url: item.url,
        label: typeof item.label === 'string' ? item.label : '',
        state: item.state === 'pending' ? 'error' : item.state === 'error' ? 'error' : 'success',
        status: item.state === 'pending' ? 'ABORT' : item.status ?? '-',
        durationMs: typeof item.durationMs === 'number' ? item.durationMs : null,
        imapPool: normalizeImapPoolStatus(item.imapPool),
      }));
    const maxId = sanitized.reduce((acc, item) => Math.max(acc, item.id), 0);
    nextRequestId = maxId + 1;
    return sanitized;
  } catch {
    return [];
  }
}

function persistLogs() {
  if (typeof window === 'undefined') return;
  try {
    window.sessionStorage.setItem(
      SESSION_STORAGE_KEY,
      JSON.stringify(logEntries.slice(-MAX_LOG_ENTRIES))
    );
  } catch {
    // sessionStorage 容量超過や無効時は無視
  }
}

function emitChange() {
  listeners.forEach((listener) => listener());
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

function getStatusSnapshot(): string | null {
  if (activeRequests.length === 0) return null;
  return activeRequests[activeRequests.length - 1].label;
}

function getServerStatusSnapshot(): string | null {
  return null;
}

function getLogsSnapshot(): NetworkLogEntry[] {
  return logEntries;
}

function getServerLogsSnapshot(): NetworkLogEntry[] {
  return EMPTY_LOGS;
}

function formatTimeMs(date: Date): string {
  const hh = String(date.getHours()).padStart(2, '0');
  const mm = String(date.getMinutes()).padStart(2, '0');
  const ss = String(date.getSeconds()).padStart(2, '0');
  const ms = String(date.getMilliseconds()).padStart(3, '0');
  return `${hh}:${mm}:${ss}.${ms}`;
}

function extractUrl(input: RequestInfo | URL): string {
  if (typeof input === 'string') return input;
  if (input instanceof URL) return `${input.pathname}${input.search}`;
  if (typeof window !== 'undefined' && input.url.startsWith(window.location.origin)) {
    return input.url.slice(window.location.origin.length);
  }
  return input.url;
}

function extractMethod(input: RequestInfo | URL, init?: RequestInit): string {
  if (init?.method) return init.method.toUpperCase();
  if (typeof Request !== 'undefined' && input instanceof Request) {
    return input.method.toUpperCase();
  }
  return 'GET';
}

export const DEFAULT_FETCH_TIMEOUT_MS = 20_000;
export const STREAM_FETCH_TIMEOUT_MS = 30_000;
export const AI_FETCH_TIMEOUT_MS = 35_000;
export const HEAVY_FETCH_TIMEOUT_MS = 60_000;

export class FetchTimeoutError extends Error {
  readonly timeoutMs: number;

  constructor(timeoutMs: number) {
    const sec = Math.max(1, Math.round(timeoutMs / 1000));
    super(`通信がタイムアウトしました (${sec}秒)`);
    this.name = 'TimeoutError';
    this.timeoutMs = timeoutMs;
  }
}

export function isFetchTimeoutError(err: unknown): err is Error {
  return err instanceof Error && (err.name === 'TimeoutError' || err instanceof FetchTimeoutError);
}

export function getFetchErrorMessage(err: unknown, fallback: string): string {
  if (isFetchTimeoutError(err)) {
    return err.message || '通信がタイムアウトしました。時間をおいて再試行してください';
  }
  return fallback;
}

/**
 * URL パスから API 種別に応じた適切なタイムアウト時間（ミリ秒）を解決します。
 */
export function resolveRequestTimeoutMs(input: RequestInfo | URL): number {
  const url = extractUrl(input);

  if (url.includes('/ai-analysis') && !url.includes('/ai-analysis/prompt')) {
    return AI_FETCH_TIMEOUT_MS;
  }
  if (url.includes('/api/messages/stream')) {
    return STREAM_FETCH_TIMEOUT_MS;
  }
  if (
    url.includes('/api/folders/counts') ||
    url.includes('/api/folders/append-eml') ||
    url.includes('/api/messages/send') ||
    url.includes('/api/messages/drafts') ||
    url.includes('/attachments/') ||
    url.includes('/api/sort-rules/senders') ||
    url.includes('/api/messages/batch-')
  ) {
    return HEAVY_FETCH_TIMEOUT_MS;
  }
  return DEFAULT_FETCH_TIMEOUT_MS;
}

/**
 * URL パスから通信中の表示と通信ログに使うデフォルト表示ラベルを解決します。
 */
export function resolveRequestLabel(input: RequestInfo | URL): string {
  const url = extractUrl(input);

  if (url.includes('/api/folders/counts')) return 'フォルダーの通数を取得中...';
  if (url.includes('/api/folders/append-eml')) return 'EMLファイルを取込中...';
  if (url.includes('/api/folders')) return 'フォルダーを更新中...';
  if (url.includes('/api/quota')) return 'メールボックス容量を取得中...';
  if (url.includes('/api/messages/stream')) return 'メール一覧を読み込み中...';
  if (url.includes('/api/messages/batch-delete')) return 'メールを削除中...';
  if (url.includes('/api/messages/batch-move')) return 'メールを移動中...';
  if (url.includes('/api/messages/batch-dispatch')) return 'メールを振り分け中...';
  if (url.includes('/api/messages/batch-seen')) return '既読状態を更新中...';
  if (url.includes('/api/messages/batch-flagged')) return 'スター状態を更新中...';
  if (url.includes('/api/messages/send')) return 'メールを送信中...';
  if (url.includes('/api/messages/drafts')) return '下書きを保存中...';
  if (url.includes('/api/messages/uids')) return '対象メールを取得中...';
  if (url.includes('/ai-analysis/prompt')) return 'AIプロンプトを取得中...';
  if (url.includes('/ai-analysis')) return 'AI診断を実行中...';
  if (url.includes('/api/messages/')) return 'メール詳細を取得中...';
  if (url.includes('/api/sort-rules/senders')) return '差出人を確認中...';
  if (url.includes('/api/sort-rules')) return '振り分け設定を通信中...';
  if (url.includes('/api/domain-info')) return 'ドメイン情報を取得中...';
  if (url.includes('/api/debug/info')) return '診断情報を取得中...';
  if (
    url.includes('/api/login') ||
    url.includes('/api/logout') ||
    url.includes('/api/accounts') ||
    url.includes('/api/status')
  ) {
    return 'アカウント情報を通信中...';
  }
  return '通信中...';
}

/**
 * 通信中状態・通信ログ（sessionStorage 最大100件）・タイムアウト制御を一元管理する共通 fetch ラッパー。
 */
export async function trackedFetch(
  input: RequestInfo | URL,
  init?: RequestInit,
  label?: string,
  timeoutMs?: number
): Promise<Response> {
  const id = nextRequestId++;
  const resolvedLabel = label || resolveRequestLabel(input);
  const resolvedTimeoutMs = timeoutMs ?? resolveRequestTimeoutMs(input);
  const url = extractUrl(input);
  const method = extractMethod(input, init);
  const startMs = Date.now();
  const startedAt = formatTimeMs(new Date(startMs));

  const newEntry: NetworkLogEntry = {
    id,
    startedAt,
    method,
    url,
    label: resolvedLabel.replace(/\.{3}$/, ''),
    state: 'pending',
    status: '...',
    durationMs: null,
  };
  activeRequests = [...activeRequests, { id, label: resolvedLabel }];
  logEntries = [...logEntries, newEntry].slice(-MAX_LOG_ENTRIES);
  persistLogs();
  emitChange();

  const controller = new AbortController();
  const externalSignal =
    init?.signal ??
    (typeof Request !== 'undefined' && input instanceof Request ? input.signal : undefined);
  let timedOut = false;

  const onExternalAbort = () => {
    controller.abort(externalSignal?.reason);
  };

  if (externalSignal) {
    if (externalSignal.aborted) {
      controller.abort(externalSignal.reason);
    } else {
      externalSignal.addEventListener('abort', onExternalAbort, { once: true });
    }
  }

  const timerId =
    resolvedTimeoutMs > 0
      ? setTimeout(() => {
          timedOut = true;
          controller.abort();
        }, resolvedTimeoutMs)
      : null;

  try {
    const res = await fetch(input, { ...init, signal: controller.signal });
    responseLogIds.set(res, id);
    const durationMs = Date.now() - startMs;
    const imapPool = normalizeImapPoolStatus(res.headers.get('X-Imap-Pool'));
    logEntries = logEntries.map((entry) =>
      entry.id === id
        ? {
            ...entry,
            state: res.ok ? 'success' : 'error',
            status: res.status,
            durationMs,
            ...(imapPool ? { imapPool } : {}),
          }
        : entry
    );
    persistLogs();
    return res;
  } catch (err) {
    const durationMs = Date.now() - startMs;
    const isAbort = !timedOut && err instanceof Error && err.name === 'AbortError';
    const statusLabel = timedOut ? 'TIMEOUT' : isAbort ? 'ABORT' : 'ERR';
    logEntries = logEntries.map((entry) =>
      entry.id === id
        ? {
            ...entry,
            state: 'error',
            status: statusLabel,
            durationMs,
          }
        : entry
    );
    persistLogs();
    if (timedOut) {
      throw new FetchTimeoutError(resolvedTimeoutMs);
    }
    throw err;
  } finally {
    if (timerId !== null) {
      clearTimeout(timerId);
    }
    if (externalSignal) {
      externalSignal.removeEventListener('abort', onExternalAbort);
    }
    activeRequests = activeRequests.filter((req) => req.id !== id);
    emitChange();
  }
}

/**
 * SSE 完了時など、レスポンス確定後に判明した IMAP プール状態（HIT / MISS / HIT/MISS）を通信ログへ反映します。
 */
export function updateNetworkLogImapPool(res: Response, rawStatus: string | null | undefined): void {
  const id = responseLogIds.get(res);
  const imapPool = normalizeImapPoolStatus(rawStatus);
  if (id === undefined || !imapPool) return;
  let updated = false;
  logEntries = logEntries.map((entry) => {
    if (entry.id === id && entry.imapPool !== imapPool) {
      updated = true;
      return { ...entry, imapPool };
    }
    return entry;
  });
  if (updated) {
    persistLogs();
    emitChange();
  }
}

/**
 * 記録されている通信ログをクリアします。
 */
export function clearNetworkLogs(): void {
  logEntries = [];
  if (typeof window !== 'undefined') {
    try {
      window.sessionStorage.removeItem(SESSION_STORAGE_KEY);
    } catch {
      // ignore
    }
  }
  emitChange();
}

/**
 * 現在進行中の通信ラベル（なければ null）を購読するフック。
 */
export function useNetworkStatus(): string | null {
  return useSyncExternalStore(subscribe, getStatusSnapshot, getServerStatusSnapshot);
}

/**
 * 記録された通信ログ一覧（最大100件）を購読するフック。
 */
export function useNetworkLogs(): NetworkLogEntry[] {
  return useSyncExternalStore(subscribe, getLogsSnapshot, getServerLogsSnapshot);
}
