import { describe, expect, it, vi } from 'vitest';
import { buildMailStreamUrl, consumeMailStreamSse } from './mailStream';

function streamFromChunks(chunks: string[]): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  return new ReadableStream<Uint8Array>({
    start(controller) {
      for (const chunk of chunks) {
        controller.enqueue(encoder.encode(chunk));
      }
      controller.close();
    },
  });
}

describe('mailStream', () => {
  describe('buildMailStreamUrl', () => {
    it('builds base list stream URL without search params when query is empty and condition is all', () => {
      const url = buildMailStreamUrl({ folder: 'INBOX/Sub Folder', page: 2 });
      expect(url).toBe(
        '/api/messages/stream?folder=INBOX%2FSub%20Folder&page=2&chunkSize=10&sort=arrival'
      );
    });

    it('includes refresh, sort, and search params when query or condition is active', () => {
      const url = buildMailStreamUrl({
        folder: 'INBOX',
        page: 1,
        refresh: true,
        query: '  invoice  ',
        since: '6m',
        target: 'subject',
        offset: 1,
        sort: 'date',
        condition: 'unread',
      });
      expect(url).toBe(
        '/api/messages/stream?folder=INBOX&page=1&chunkSize=10&refresh=true&sort=date&q=invoice&since=6m&target=subject&offset=1&condition=unread'
      );
    });

    it('treats non-all condition as search even when query is blank', () => {
      const url = buildMailStreamUrl({
        folder: 'INBOX',
        page: 1,
        query: '   ',
        condition: 'starred',
      });
      expect(url).toContain('&q=&since=3m&target=header&offset=0&condition=starred');
    });
  });

  describe('consumeMailStreamSse', () => {
    it('parses meta, chunk, prefetch, done, and error events across split chunks', async () => {
      const onMeta = vi.fn();
      const onChunk = vi.fn();
      const onPrefetch = vi.fn();
      const onDone = vi.fn();
      const onError = vi.fn();

      const body = streamFromChunks([
        'event: meta\ndata: {"page":1,"size":50,"totalMessages":2,"totalPages":1,',
        '"hasPrevious":false,"hasNext":false,"folderTotalMessages":2}\n\n',
        'event: chunk\ndata: {"chunkIndex":0,"emails":[{"uid":10,"subject":"A","from":"a@example.com","sentDate":"2026-01-01","seen":false,"flagged":false,"hasAttachment":false,"fromCache":false,"hasOneClickUnsubscribe":false}]}\n\n',
        'event: chunk\ndata: {"chunkIndex":1,"emails":[{"uid":11,"subject":"B","from":"b@example.com","sentDate":"2026-01-02","seen":true,"flagged":false,"hasAttachment":false,"fromCache":false,"hasOneClickUnsubscribe":false}]}\n\n',
        'event: prefetch\ndata: {"emails":[{"uid":12,"subject":"C","from":"c@example.com","sentDate":"2026-01-03","seen":true,"flagged":false,"hasAttachment":false,"fromCache":false,"hasOneClickUnsubscribe":false}]}\n\n',
        'event: error\ndata: {"error":"一部取得失敗"}\n\n',
        'event: done\ndata: {}\n\n',
      ]);

      await consumeMailStreamSse(body, { onMeta, onChunk, onPrefetch, onDone, onError });

      expect(onMeta).toHaveBeenCalledTimes(1);
      expect(onMeta).toHaveBeenCalledWith(expect.objectContaining({ page: 1, totalMessages: 2 }));
      expect(onChunk).toHaveBeenCalledTimes(2);
      expect(onChunk.mock.calls[0][1]).toBe(true);
      expect(onChunk.mock.calls[0][0]).toHaveLength(1);
      expect(onChunk.mock.calls[1][1]).toBe(false);
      expect(onPrefetch).toHaveBeenCalledTimes(1);
      expect(onError).toHaveBeenCalledWith('一部取得失敗');
      expect(onDone).toHaveBeenCalledWith(undefined);
    });

    it('passes imapPool status from done event to onDone', async () => {
      const body = streamFromChunks([
        'event: done\ndata: {"status":"done","totalLoaded":1,"imapPool":"HIT"}\n\n',
      ]);
      const onDone = vi.fn();

      await consumeMailStreamSse(body, {
        onMeta: vi.fn(),
        onChunk: vi.fn(),
        onPrefetch: vi.fn(),
        onDone,
        onError: vi.fn(),
      });

      expect(onDone).toHaveBeenCalledWith('HIT');
    });

    it('continues processing after malformed JSON events', async () => {
      const consoleSpy = vi.spyOn(console, 'error').mockImplementation(() => {});
      const onDone = vi.fn();

      const body = streamFromChunks([
        'event: chunk\ndata: {not-valid-json\n\n',
        'event: done\ndata: {}\n\n',
      ]);

      await consumeMailStreamSse(body, {
        onMeta: vi.fn(),
        onChunk: vi.fn(),
        onPrefetch: vi.fn(),
        onDone,
        onError: vi.fn(),
      });

      expect(consoleSpy).toHaveBeenCalled();
      expect(onDone).toHaveBeenCalledTimes(1);
      consoleSpy.mockRestore();
    });
  });
});
