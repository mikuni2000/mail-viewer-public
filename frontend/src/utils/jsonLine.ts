/**
 * 改行で終わる 1 行の JSON を、応答の終了を待たずに読み取ります（改行がなければ末尾まで読む）。
 * サーバーは送信後に接続の後片付けを行うため、残りは中断せずに読み切ります。
 */
export async function readJsonLine<T>(body: ReadableStream<Uint8Array> | null): Promise<T> {
  if (!body) throw new Error('応答が空です');
  const reader = body.getReader();
  const decoder = new TextDecoder();
  let text = '';

  while (true) {
    const { done, value } = await reader.read();
    const chunk = decoder.decode(value, { stream: !done });
    const lineEnd = chunk.indexOf('\n');
    text += lineEnd >= 0 ? chunk.slice(0, lineEnd) : chunk;
    if (done) break;
    if (lineEnd >= 0) {
      void drain(reader);
      break;
    }
  }
  return JSON.parse(text) as T;
}

async function drain(reader: ReadableStreamDefaultReader<Uint8Array>): Promise<void> {
  try {
    while (!(await reader.read()).done);
  } catch {
    // 必要なデータは受信済みのため、後片付け中の切断は無視する
  }
}
