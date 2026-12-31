import { MailPageMeta, MailSummary, SearchCondition } from '../types/mail';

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
  onDone: (imapPool?: string) => void;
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
          callbacks.onDone(typeof data.imapPool === 'string' ? data.imapPool : undefined);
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
