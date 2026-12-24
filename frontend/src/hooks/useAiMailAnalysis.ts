import { useCallback, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { AiAnalysisSummary, AiMailAnalysis, AiPromptPreview, MailDetail } from '../types/mail';
import { ApiError, unwrap } from '../api/client';
import { aiApi } from '../api/mailService';
import { aiPromptQuery } from '../api/queries';
import { getFetchErrorMessage } from '../utils/networkActivity';
import type { ToastType } from './useToast';

export interface UseAiMailAnalysisOptions {
  currentFolder: string;
  showToast: (message: string, type?: ToastType) => void;
  onAnalysisSuccess?: (uid: number, summary: AiAnalysisSummary) => void;
}

/**
 * メール詳細画面の AI 診断（オンデマンド実行・再診断・ローディング・モーダル表示）を管理するフック。
 */
export function useAiMailAnalysis({
  currentFolder,
  showToast,
  onAnalysisSuccess,
}: UseAiMailAnalysisOptions) {
  const queryClient = useQueryClient();
  const [isOpen, setIsOpen] = useState<boolean>(false);
  const [result, setResult] = useState<AiMailAnalysis | null>(null);
  const [error, setError] = useState<string>('');
  const [targetSubject, setTargetSubject] = useState<string>('');
  const [promptOpen, setPromptOpen] = useState<boolean>(false);
  const [promptLoading, setPromptLoading] = useState<boolean>(false);
  const [promptPreview, setPromptPreview] = useState<AiPromptPreview | null>(null);
  const [promptError, setPromptError] = useState<string>('');
  const targetDetailRef = useRef<MailDetail | null>(null);

  const analyzeMutation = useMutation({
    mutationFn: async ({
      detail,
      refresh,
    }: {
      detail: MailDetail;
      refresh: boolean;
    }): Promise<AiMailAnalysis> => {
      const folder = detail.folder || currentFolder;
      return unwrap(
        await aiApi.analyze(detail.uid, folder, refresh),
        'AI 診断に失敗しました'
      );
    },
  });
  const loading = analyzeMutation.isPending;

  const runAnalysis = useCallback(
    async (detail: MailDetail, refresh: boolean = false) => {
      if (analyzeMutation.isPending) return;
      targetDetailRef.current = detail;
      setTargetSubject(detail.subject || '(題名なし)');
      setResult(null);
      setError('');
      setPromptOpen(false);
      setPromptPreview(null);
      setPromptError('');
      setIsOpen(true);

      try {
        const analysis = await analyzeMutation.mutateAsync({ detail, refresh });
        setResult(analysis);
        onAnalysisSuccess?.(detail.uid, {
          phishingScore: analysis.phishingScore,
          phishingRank: analysis.phishingRank,
          qualityScore: analysis.qualityScore,
          qualityRank: analysis.qualityRank,
        });
      } catch (err) {
        const msg =
          err instanceof ApiError
            ? err.message
            : getFetchErrorMessage(err, 'AI 診断の通信中にエラーが発生しました');
        setError(msg);
        showToast(msg, 'error');
      }
    },
    [analyzeMutation, onAnalysisSuccess, showToast]
  );

  const reanalyze = useCallback(() => {
    const detail = targetDetailRef.current;
    if (detail) {
      void runAnalysis(detail, true);
    }
  }, [runAnalysis]);

  const togglePromptPreview = useCallback(async () => {
    const nextOpen = !promptOpen;
    setPromptOpen(nextOpen);
    if (!nextOpen || promptPreview || promptLoading) return;

    const detail = targetDetailRef.current;
    if (!detail) return;
    const folder = detail.folder || currentFolder;
    setPromptLoading(true);
    setPromptError('');

    try {
      const preview = await queryClient.fetchQuery(aiPromptQuery(folder, detail.uid));
      setPromptPreview(preview);
    } catch (err) {
      const msg =
        err instanceof ApiError
          ? err.message
          : getFetchErrorMessage(err, 'プロンプトの取得中に通信エラーが発生しました');
      setPromptError(msg);
    } finally {
      setPromptLoading(false);
    }
  }, [currentFolder, promptLoading, promptOpen, promptPreview, queryClient]);

  const closeModal = useCallback(() => {
    setIsOpen(false);
  }, []);

  return {
    isAiAnalysisModalOpen: isOpen,
    aiAnalysisLoading: loading,
    aiAnalysisResult: result,
    aiAnalysisError: error,
    aiAnalysisSubject: targetSubject,
    aiPromptOpen: promptOpen,
    aiPromptLoading: promptLoading,
    aiPromptPreview: promptPreview,
    aiPromptError: promptError,
    toggleAiPromptPreview: togglePromptPreview,
    runAiAnalysis: runAnalysis,
    reanalyzeAiAnalysis: reanalyze,
    closeAiAnalysisModal: closeModal,
  };
}
