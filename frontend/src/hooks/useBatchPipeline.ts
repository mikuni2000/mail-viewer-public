'use client';

import React, { useState, useRef, useCallback } from 'react';

// バッチ操作（移動・振り分け・削除・全件操作）のチャンクサイズ（50件単位）
export const BATCH_CHUNK_SIZE = 50;

export interface BatchModalConfig {
  isOpen: boolean;
  phase: 'confirm' | 'processing' | 'completed';
  title: string;
  // 確認
  confirmMessage?: React.ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  isDanger?: boolean;
  onConfirm?: () => void;
  onCancel?: () => void;
  // 進捗
  current?: number;
  total?: number;
  currentChunk?: number;
  totalChunks?: number;
  isAborting?: boolean;
  onAbort?: () => void;
  // 結果
  totalProcessed?: number;
  movedCount?: number;
  skippedCount?: number;
  destinations?: Record<string, number>;
}

export interface BatchPipelineOptions {
  targets: number[];
  processingTitle: string;
  completedTitle: string;
  defaultDestinationName?: string;
  beforeStart?: () => Promise<void>;
  processChunk: (chunk: number[], chunkIndex: number) => Promise<{
    movedCount?: number;
    skippedCount?: number;
    destinations?: Record<string, number>;
  }>;
  onAfterAll?: () => Promise<void>;
}

/**
 * 共通バッチ実行エンジン（二層チャンク＆シームレスモーダル進捗制御）を管理するカスタムフック
 */
export function useBatchPipeline() {
  const [batchModalConfig, setBatchModalConfig] = useState<BatchModalConfig | null>(null);
  const abortBatchRef = useRef<boolean>(false);

  const executeBatchPipeline = useCallback(
    async ({
      targets,
      processingTitle,
      completedTitle,
      defaultDestinationName,
      beforeStart,
      processChunk,
      onAfterAll,
    }: BatchPipelineOptions) => {
      if (beforeStart) {
        await beforeStart();
      }
      const totalChunks = Math.ceil(targets.length / BATCH_CHUNK_SIZE);
      abortBatchRef.current = false;

      const preventUnload = (e: BeforeUnloadEvent) => {
        e.preventDefault();
        e.returnValue = '';
      };
      window.addEventListener('beforeunload', preventUnload);

      setBatchModalConfig({
        isOpen: true,
        phase: 'processing',
        title: processingTitle,
        current: 0,
        total: targets.length,
        currentChunk: 1,
        totalChunks,
        isAborting: false,
        onAbort: () => {
          abortBatchRef.current = true;
          setBatchModalConfig((prev) => (prev ? { ...prev, isAborting: true } : null));
        },
      });

      let accumulatedProcessed = 0;
      let accumulatedMoved = 0;
      let accumulatedSkipped = 0;
      const accumulatedDestinations: Record<string, number> = {};

      try {
        for (let i = 0; i < targets.length; i += BATCH_CHUNK_SIZE) {
          if (abortBatchRef.current) break;

          const chunkIndex = Math.floor(i / BATCH_CHUNK_SIZE) + 1;
          const chunk = targets.slice(i, i + BATCH_CHUNK_SIZE);

          try {
            const res = await processChunk(chunk, chunkIndex);
            const moved = res.movedCount ?? chunk.length;
            const skipped = res.skippedCount ?? 0;
            accumulatedProcessed += chunk.length;
            accumulatedMoved += moved;
            accumulatedSkipped += skipped;

            if (res.destinations) {
              for (const [dest, count] of Object.entries(res.destinations)) {
                accumulatedDestinations[dest] = (accumulatedDestinations[dest] || 0) + count;
              }
            }
          } catch (_) {
            accumulatedProcessed += chunk.length;
            accumulatedSkipped += chunk.length;
          }

          setBatchModalConfig((prev) =>
            prev
              ? {
                  ...prev,
                  currentChunk: chunkIndex,
                  current: accumulatedProcessed,
                  movedCount: accumulatedMoved,
                  skippedCount: accumulatedSkipped,
                }
              : null
          );
        }
      } finally {
        window.removeEventListener('beforeunload', preventUnload);

        if (onAfterAll) {
          try {
            await onAfterAll();
          } catch (_) {}
        }

        // 完了状態へのシームレスな切替（100%表示が視認できるよう少し間を空ける）
        await new Promise((r) => setTimeout(r, 200));

        const finalDestinations =
          Object.keys(accumulatedDestinations).length > 0
            ? accumulatedDestinations
            : defaultDestinationName
            ? { [defaultDestinationName]: accumulatedMoved }
            : undefined;

        setBatchModalConfig({
          isOpen: true,
          phase: 'completed',
          title: abortBatchRef.current ? `${completedTitle}（処理済み分）` : completedTitle,
          totalProcessed: accumulatedProcessed,
          movedCount: accumulatedMoved,
          skippedCount: accumulatedSkipped > 0 ? accumulatedSkipped : accumulatedProcessed - accumulatedMoved,
          destinations: finalDestinations,
        });
      }
    },
    []
  );

  return {
    batchModalConfig,
    setBatchModalConfig,
    executeBatchPipeline,
  };
}
