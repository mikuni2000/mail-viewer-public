import createClient from 'openapi-fetch';
import type { paths } from './schema';
import { trackedFetch } from '../utils/networkActivity';

/**
 * アクティブアカウントID（X-Account-Id ヘッダー）と 401 時のハンドラは、認証フック (`useAuthAccounts`) が登録する。
 * API クライアントと authFetch はアプリ全体で 1 つの通信経路を共有する。
 */
let accountIdGetter: () => string = () => '';
let unauthorizedHandler: (() => void) | null = null;

export function configureApiSession(options: {
  getActiveAccountId: () => string;
  onUnauthorized: () => void;
}): void {
  accountIdGetter = options.getActiveAccountId;
  unauthorizedHandler = options.onUnauthorized;
}

const sameOriginBaseUrl =
  typeof window !== 'undefined' &&
  window.location?.origin &&
  window.location.origin !== 'null'
    ? window.location.origin
    : '';

/**
 * セッション認証系 API (`/api/status`, `/api/login`, `/api/logout`, `/api/accounts/*`) 向けクライアント。
 * `X-Account-Id` を付与せず、401 でも再ログインモーダルを起動しない（認証エラーは画面側で直接処理する）。
 */
export const sessionApi = createClient<paths>({
  baseUrl: sameOriginBaseUrl,
  credentials: 'same-origin',
  fetch: (request: Request) => trackedFetch(request),
});

/**
 * X-Account-Id を自動付与し、通信状態の追跡・401 検知を行う fetch ラッパー。
 * `init.headers` で X-Account-Id を指定した場合は、アクティブアカウントより優先する。
 * 型付きクライアントで扱えない用途（SSE ストリーム・multipart メール送信/下書き保存）で使用する。
 */
export async function authFetch(
  input: RequestInfo | URL,
  init?: RequestInit,
  label?: string
): Promise<Response> {
  const accountId = accountIdGetter();
  let res: Response;
  if (input instanceof Request && !init?.headers) {
    if (accountId) {
      input.headers.set('X-Account-Id', accountId);
    }
    res = await trackedFetch(input, init, label);
  } else {
    const headers = new Headers(input instanceof Request ? input.headers : undefined);
    new Headers(init?.headers).forEach((value, key) => headers.set(key, value));
    if (accountId && !headers.has('X-Account-Id')) {
      headers.set('X-Account-Id', accountId);
    }
    res = await trackedFetch(input, { ...init, headers }, label);
  }
  if (res.status === 401) {
    unauthorizedHandler?.();
  }
  return res;
}

/** OpenAPI 生成型 (`paths`) に基づく型安全な API クライアント。 */
export const api = createClient<paths>({
  baseUrl: sameOriginBaseUrl,
  credentials: 'same-origin',
  fetch: (request: Request) => trackedFetch(request),
});

api.use({
  onRequest({ request }) {
    const accountId = accountIdGetter();
    if (accountId) {
      request.headers.set('X-Account-Id', accountId);
    }
    return request;
  },
  onResponse({ response }) {
    if (response.status === 401) {
      unauthorizedHandler?.();
    }
    return response;
  },
});

/** 通信ログ上のラベルを指定するための、リクエスト単位の fetch 上書き。 */
export function withLabel(label: string) {
  return { fetch: (request: Request) => trackedFetch(request, undefined, label) };
}

/**
 * openapi-fetch の `error` ボディ（`ApiErrorResponse`）または HTTP ステータスからエラーメッセージを組み立てます。
 */
export function apiErrorMessage(error: unknown, fallback: string, status?: number): string {
  const message = (error as { error?: unknown } | undefined)?.error;
  if (typeof message === 'string' && message) return message;
  return status ? `${fallback} (${status})` : fallback;
}

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number
  ) {
    super(message);
    this.name = 'ApiError';
  }
}

/**
 * openapi-fetch の戻り値から `data` を取り出し、HTTP エラー時は `ApiError` を投げます（TanStack Query 向け）。
 */
export function unwrap<T>(
  result: { data?: T; error?: unknown; response: Response },
  fallback: string
): T {
  if (result.error !== undefined || result.data === undefined) {
    throw new ApiError(
      apiErrorMessage(result.error, fallback, result.response.status),
      result.response.status
    );
  }
  return result.data;
}
