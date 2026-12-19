'use client';

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { SortRule, SortRuleTestSample } from '../types/mail';
import { getRegistrableDomain } from '../utils/domainUtils';
import { fetchFolderUidsApi, testSortRulesChunkApi } from '../utils/mailApi';

const TEST_CHUNK_SIZE = 100;
const MAX_SAMPLES_PER_BUCKET = 5;
export const MAX_DISPLAY_CANDIDATE_DOMAINS = 100;

export type SortRuleTestPhase =
  | 'idle'
  | 'loading-uids'
  | 'testing'
  | 'completed'
  | 'aborted'
  | 'error';

export interface UseSortRuleTestOptions {
  isOpen: boolean;
  folder?: string;
  authFetch: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>;
}

function mergeDomainCountMap(
  prev: Record<string, number>,
  incoming?: Record<string, number>
): Record<string, number> {
  if (!incoming) return prev;
  const next = { ...prev };
  for (const [rawDomain, cnt] of Object.entries(incoming)) {
    const orgDomain =
      rawDomain === '(不明)' ? '(不明)' : getRegistrableDomain(rawDomain) || rawDomain;
    next[orgDomain] = (next[orgDomain] || 0) + cnt;
  }
  return next;
}

export function useSortRuleTest({ isOpen, folder, authFetch }: UseSortRuleTestOptions) {
  const [phase, setPhase] = useState<SortRuleTestPhase>('idle');
  const [totalUids, setTotalUids] = useState<number>(0);
  const [processedCount, setProcessedCount] = useState<number>(0);
  const [cachedCount, setCachedCount] = useState<number>(0);
  const [fetchedCount, setFetchedCount] = useState<number>(0);
  const [ruleHitCounts, setRuleHitCounts] = useState<Record<string, number>>({});
  const [unmatchedCount, setUnmatchedCount] = useState<number>(0);
  const [ruleSamples, setRuleSamples] = useState<Record<string, SortRuleTestSample[]>>({});
  const [unmatchedSamples, setUnmatchedSamples] = useState<SortRuleTestSample[]>([]);
  const [unmatchedDomainCounts, setUnmatchedDomainCounts] = useState<Record<string, number>>({});
  const [errorMsg, setErrorMsg] = useState<string>('');
  const [rulesDirtySinceTest, setRulesDirtySinceTest] = useState<boolean>(false);

  const abortRef = useRef<AbortController | null>(null);
  const seqRef = useRef<number>(0);

  const resetTest = useCallback(() => {
    seqRef.current += 1;
    abortRef.current?.abort();
    abortRef.current = null;
    setPhase('idle');
    setTotalUids(0);
    setProcessedCount(0);
    setCachedCount(0);
    setFetchedCount(0);
    setRuleHitCounts({});
    setUnmatchedCount(0);
    setRuleSamples({});
    setUnmatchedSamples([]);
    setUnmatchedDomainCounts({});
    setErrorMsg('');
    setRulesDirtySinceTest(false);
  }, []);

  useEffect(() => {
    if (!isOpen) {
      resetTest();
    }
  }, [isOpen, resetTest]);

  const abortTest = useCallback(() => {
    seqRef.current += 1;
    abortRef.current?.abort();
    abortRef.current = null;
    setPhase((prev) => (prev === 'loading-uids' || prev === 'testing' ? 'aborted' : prev));
  }, []);

  const markRulesDirty = useCallback(() => {
    setRulesDirtySinceTest((prev) => (phase !== 'idle' ? true : prev));
  }, [phase]);

  const runTest = useCallback(
    async (targetRules: SortRule[]) => {
      if (!folder) return;
      const seq = ++seqRef.current;
      abortRef.current?.abort();
      const controller = new AbortController();
      abortRef.current = controller;

      const isStale = () => seqRef.current !== seq || controller.signal.aborted;

      setPhase('loading-uids');
      setTotalUids(0);
      setProcessedCount(0);
      setCachedCount(0);
      setFetchedCount(0);
      setRuleHitCounts({});
      setUnmatchedCount(0);
      setRuleSamples({});
      setUnmatchedSamples([]);
      setUnmatchedDomainCounts({});
      setErrorMsg('');
      setRulesDirtySinceTest(false);

      try {
        const uids = await fetchFolderUidsApi(authFetch, folder, controller.signal);
        if (isStale()) return;

        setTotalUids(uids.length);
        if (uids.length === 0) {
          setPhase('completed');
          return;
        }

        setPhase('testing');

        for (let i = 0; i < uids.length; i += TEST_CHUNK_SIZE) {
          if (isStale()) return;
          const chunk = uids.slice(i, i + TEST_CHUNK_SIZE);
          const res = await testSortRulesChunkApi(
            authFetch,
            folder,
            chunk,
            targetRules,
            controller.signal
          );
          if (isStale()) return;

          setProcessedCount((prev) => prev + (res.processedCount || 0));
          setCachedCount((prev) => prev + (res.cachedCount || 0));
          setFetchedCount((prev) => prev + (res.fetchedCount || 0));
          setUnmatchedCount((prev) => prev + (res.unmatchedCount || 0));

          if (res.ruleHitCounts) {
            setRuleHitCounts((prev) => {
              const next = { ...prev };
              for (const [key, cnt] of Object.entries(res.ruleHitCounts)) {
                next[key] = (next[key] || 0) + cnt;
              }
              return next;
            });
          }

          if (res.ruleSamples) {
            setRuleSamples((prev) => {
              const next: Record<string, SortRuleTestSample[]> = { ...prev };
              for (const [key, incoming] of Object.entries(res.ruleSamples)) {
                const existing = next[key] || [];
                if (existing.length < MAX_SAMPLES_PER_BUCKET && incoming.length > 0) {
                  next[key] = [...existing, ...incoming].slice(0, MAX_SAMPLES_PER_BUCKET);
                }
              }
              return next;
            });
          }

          if (res.unmatchedSamples && res.unmatchedSamples.length > 0) {
            setUnmatchedSamples((prev) => {
              if (prev.length >= MAX_SAMPLES_PER_BUCKET) return prev;
              return [...prev, ...res.unmatchedSamples].slice(0, MAX_SAMPLES_PER_BUCKET);
            });
          }

          setUnmatchedDomainCounts((prev) => mergeDomainCountMap(prev, res.unmatchedDomainCounts));
        }

        if (!isStale()) {
          setPhase('completed');
        }
      } catch (err) {
        if (isStale()) return;
        setErrorMsg(err instanceof Error ? err.message : '振り分けテストに失敗しました');
        setPhase('error');
      }
    },
    [authFetch, folder]
  );

  const sortedDomains = useMemo(() => {
    return Object.entries(unmatchedDomainCounts).sort(
      (a, b) => b[1] - a[1] || a[0].localeCompare(b[0])
    );
  }, [unmatchedDomainCounts]);

  const displayedDomains = useMemo(
    () => sortedDomains.slice(0, MAX_DISPLAY_CANDIDATE_DOMAINS),
    [sortedDomains]
  );

  const omittedDomainCount = Math.max(0, sortedDomains.length - MAX_DISPLAY_CANDIDATE_DOMAINS);
  const isRunning = phase === 'loading-uids' || phase === 'testing';
  const hasTestResult = phase !== 'idle';
  const progressPercent =
    totalUids > 0 ? Math.min(100, Math.round((processedCount / totalUids) * 100)) : 0;
  const matchedTotal = Math.max(0, processedCount - unmatchedCount);

  return {
    phase,
    isRunning,
    hasTestResult,
    totalUids,
    processedCount,
    cachedCount,
    fetchedCount,
    progressPercent,
    matchedTotal,
    ruleHitCounts,
    unmatchedCount,
    ruleSamples,
    unmatchedSamples,
    sortedDomains,
    displayedDomains,
    omittedDomainCount,
    errorMsg,
    rulesDirtySinceTest,
    runTest,
    abortTest,
    resetTest,
    markRulesDirty,
  };
}
