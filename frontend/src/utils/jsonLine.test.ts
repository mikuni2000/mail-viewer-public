import { describe, expect, it } from 'vitest';
import { readJsonLine } from './jsonLine';

const encode = (text: string) => new TextEncoder().encode(text);

describe('readJsonLine', () => {
  it('応答が終わるのを待たずに、改行が届いた時点で返し、残りは読み切る', async () => {
    let controller!: ReadableStreamDefaultController<Uint8Array>;
    let cancelled = false;
    const body = new ReadableStream<Uint8Array>({
      start: (c) => {
        controller = c;
      },
      cancel: () => {
        cancelled = true;
      },
    });
    const bytes = encode('{"subject":"件名\\n2行目"}\n');
    // 複数バイト文字の途中で分割する
    controller.enqueue(bytes.slice(0, 13));
    controller.enqueue(bytes.slice(13));

    await expect(readJsonLine(body)).resolves.toEqual({ subject: '件名\n2行目' });
    expect(cancelled).toBe(false);
    controller.close();
  });

  it('改行がなければ末尾まで読む', async () => {
    const body = new Response('{"uid":1}').body!;
    await expect(readJsonLine(body)).resolves.toEqual({ uid: 1 });
  });

  it('途中で切れた応答はエラーにする', async () => {
    const body = new Response('{"uid":').body!;
    await expect(readJsonLine(body)).rejects.toThrow();
  });
});
