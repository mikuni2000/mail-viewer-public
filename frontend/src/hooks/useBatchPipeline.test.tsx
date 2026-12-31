import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, renderHook } from '@testing-library/react';
import { BATCH_CHUNK_SIZE, BatchPipelineOptions, useBatchPipeline } from './useBatchPipeline';

const uids = (count: number) => Array.from({ length: count }, (_, i) => i + 1);

async function runPipeline(options: Pick<BatchPipelineOptions, 'targets' | 'processChunk'>) {
  const onAfterAll = vi.fn(async () => {});
  const { result } = renderHook(() => useBatchPipeline());
  await act(async () => {
    const done = result.current.executeBatchPipeline({
      processingTitle: '移動中',
      completedTitle: '移動完了',
      failureAction: '移動',
      defaultDestinationName: 'Work',
      onAfterAll,
      ...options,
    });
    await vi.runAllTimersAsync();
    await done;
  });
  return { config: result.current.batchModalConfig, onAfterAll };
}

describe('useBatchPipeline の結果表示', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it('すべて成功したら完了と表示する', async () => {
    const { config, onAfterAll } = await runPipeline({
      targets: uids(3),
      processChunk: async (chunk) => ({ movedCount: chunk.length }),
    });
    expect(config).toMatchObject({
      phase: 'completed',
      title: '移動完了',
      movedCount: 3,
      skippedCount: 0,
      failedCount: 0,
      destinations: { Work: 3 },
    });
    expect(onAfterAll).toHaveBeenCalledWith(0);
  });

  it('すべて失敗したら、完了ではなく失敗と表示する', async () => {
    const { config, onAfterAll } = await runPipeline({
      targets: uids(3),
      processChunk: async () => {
        throw new Error('サーバーエラー');
      },
    });
    expect(config).toMatchObject({
      phase: 'completed',
      title: 'メールを移動できませんでした',
      totalProcessed: 3,
      movedCount: 0,
      skippedCount: 0,
      failedCount: 3,
    });
    expect(config?.destinations).toBeUndefined();
    expect(onAfterAll).toHaveBeenCalledWith(3);
  });

  it('途中のチャンクだけ失敗したら、残りを続けて一部失敗と表示する', async () => {
    const { config } = await runPipeline({
      targets: uids(BATCH_CHUNK_SIZE * 2 + 10),
      processChunk: async (chunk, chunkIndex) => {
        if (chunkIndex === 2) throw new Error('サーバーエラー');
        return { movedCount: chunk.length };
      },
    });
    expect(config).toMatchObject({
      title: '一部のメールを移動できませんでした',
      movedCount: BATCH_CHUNK_SIZE + 10,
      skippedCount: 0,
      failedCount: BATCH_CHUNK_SIZE,
      destinations: { Work: BATCH_CHUNK_SIZE + 10 },
    });
  });

  it('移動不要によるスキップは失敗に数えず、理由別の件数を合算する', async () => {
    const { config } = await runPipeline({
      targets: uids(BATCH_CHUNK_SIZE + 2),
      processChunk: async (_, chunkIndex) => {
        const skipReasons: Record<string, number> =
          chunkIndex === 1 ? { FLAGGED: 1, NOT_FOUND: 1 } : { FLAGGED: 1, SAME_FOLDER: 1 };
        return { movedCount: chunkIndex === 1 ? 1 : 0, skippedCount: 2, skipReasons };
      },
    });
    expect(config).toMatchObject({
      title: '移動完了',
      movedCount: 1,
      skippedCount: 4,
      skipReasons: { FLAGGED: 2, NOT_FOUND: 1, SAME_FOLDER: 1 },
      failedCount: 0,
    });
  });
});
