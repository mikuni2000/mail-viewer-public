'use client';

import { useCallback, useRef, useState } from 'react';
import { AiAnalysisSummary, AiMailAnalysis, AiPromptPreview, MailDetail } from '../types/mail';
import { getFetchErrorMessage } from '../utils/networkActivity';

export interface UseAiMailAnalysisOptions {
  authFetch: (input: RequestInfo | URL, init?: RequestInit, label?: string) => Promise<Response>;
  currentFolder: string;
  showToast: (message: string, type?: 'info' | 'success' | 'warning' | 'error') => void;
  onAnalysisSuccess?: (uid: number, summary: AiAnalysisSummary) => void;
}

/**
 * メール詳細画面の AI 診断（オンデマンド実行・再診断・ローディング・モーダル表示）を管理するフック。
 */
export function useAiMailAnalysis({
  authFetch,
  currentFolder,
  showToast,
  onAnalysisSuccess,
}: UseAiMailAnalysisOptions) {
  const [isOpen, setIsOpen] = useState<boolean>(false);
  const [loading, setLoading] = useState<boolean>(false);
  const [result, setResult] = useState<AiMailAnalysis | null>(null);
  const [error, setError] = useState<string>('');
  const [targetSubject, setTargetSubject] = useState<string>('');
  const [promptOpen, setPromptOpen] = useState<boolean>(false);
  const [promptLoading, setPromptLoading] = useState<boolean>(false);
  const [promptPreview, setPromptPreview] = useState<AiPromptPreview | null>(null);
  const [promptError, setPromptError] = useState<string>('');
  const targetDetailRef = useRef<MailDetail | null>(null);

  const runAnalysis = useCallback(
    async (detail: MailDetail, refresh: boolean = false) => {
      if (loading) return;
      targetDetailRef.current = detail;
      const folder = detail.folder || currentFolder;
      setTargetSubject(detail.subject || '(題名なし)');
      setResult(null);
      setError('');
      setPromptOpen(false);
      setPromptPreview(null);
      setPromptError('');
      setLoading(true);
      setIsOpen(true);

      try {
        const refreshParam = refresh ? '&refresh=true' : '';
        const res = await authFetch(
          `/api/messages/${detail.uid}/ai-analysis?folder=${encodeURIComponent(folder)}${refreshParam}`,
          { method: 'POST' },
          refresh ? 'AI 再診断' : 'AI 診断'
        );
        const data = await res.json().catch(() => null);
        if (!res.ok) {
          const msg = data?.error || `AI 診断に失敗しました (HTTP ${res.status})`;
          setError(msg);
          showToast(msg, 'error');
          return;
        }
        const analysis = data as AiMailAnalysis;
        setResult(analysis);
        onAnalysisSuccess?.(detail.uid, {
          phishingScore: analysis.phishingScore,
          phishingRank: analysis.phishingRank,
          qualityScore: analysis.qualityScore,
          qualityRank: analysis.qualityRank,
        });
      } catch (err) {
        const msg = getFetchErrorMessage(err, 'AI 診断の通信中にエラーが発生しました');
        setError(msg);
        showToast(msg, 'error');
      } finally {
        setLoading(false);
      }
    },
    [authFetch, currentFolder, loading, onAnalysisSuccess, showToast]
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
      const res = await authFetch(
        `/api/messages/${detail.uid}/ai-analysis/prompt?folder=${encodeURIComponent(folder)}`,
        { method: 'GET' },
        'AI プロンプト確認'
      );
      const data = await res.json().catch(() => null);
      if (!res.ok) {
        setPromptError(data?.error || `プロンプトの取得に失敗しました (HTTP ${res.status})`);
        return;
      }
      setPromptPreview(data as AiPromptPreview);
    } catch (err) {
      setPromptError(getFetchErrorMessage(err, 'プロンプトの取得中に通信エラーが発生しました'));
    } finally {
      setPromptLoading(false);
    }
  }, [authFetch, currentFolder, promptLoading, promptOpen, promptPreview]);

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
