'use client';

import { useState, useCallback } from 'react';
import { SearchCondition } from '../types/mail';

export type SortOrder = 'arrival' | 'date' | 'seq';
export type SearchTarget = 'header' | 'from' | 'subject' | 'body';

export interface ApplySearchParams {
  query: string;
  since: string;
  target: string;
  offset: number;
  sort: SortOrder;
  condition: SearchCondition | string;
  resetViewMode: boolean;
}

export interface UseMailSearchOptions {
  onApplySearch: (params: ApplySearchParams) => void;
}

export interface ResetSearchStateOptions {
  hidePanel?: boolean;
  resetTarget?: boolean;
}

export function useMailSearch({ onApplySearch }: UseMailSearchOptions) {
  // メール検索状態
  const [showSearchPanel, setShowSearchPanel] = useState<boolean>(false);
  const [searchQueryInput, setSearchQueryInput] = useState<string>('');
  const [searchSinceInput, setSearchSinceInput] = useState<string>('3m');
  const [searchTargetInput, setSearchTargetInput] = useState<SearchTarget>('header');
  const [searchConditionInput, setSearchConditionInput] = useState<SearchCondition>('all');

  // 確定済み検索パラメータ
  const [activeQuery, setActiveQuery] = useState<string>('');
  const [activeSince, setActiveSince] = useState<string>('3m');
  const [activeTarget, setActiveTarget] = useState<SearchTarget>('header');
  const [activeOffset, setActiveOffset] = useState<number>(0);
  const [activeCondition, setActiveCondition] = useState<SearchCondition>('all');

  // 並び順状態 ('arrival': サーバー到着日時順, 'date': 送信日時順, 'seq': メッセージ番号順)
  const [sortOrder, setSortOrder] = useState<SortOrder>('arrival');
  const [sortSupported, setSortSupported] = useState<boolean | null>(null);

  const resetSearchState = useCallback((options?: ResetSearchStateOptions) => {
    if (options?.hidePanel) {
      setShowSearchPanel(false);
    }
    setSearchQueryInput('');
    if (options?.resetTarget) {
      setSearchTargetInput('header');
      setActiveTarget('header');
    }
    setSearchConditionInput('all');
    setActiveQuery('');
    setActiveCondition('all');
    setActiveOffset(0);
  }, []);

  function handleSearchSubmit() {
    const q = searchQueryInput.trim();
    const cond = searchConditionInput;
    if (!q && cond === 'all') return;
    setActiveQuery(q);
    setActiveSince(searchSinceInput);
    setActiveTarget(searchTargetInput);
    setActiveCondition(cond);
    setActiveOffset(0);
    onApplySearch({
      query: q,
      since: searchSinceInput,
      target: searchTargetInput,
      offset: 0,
      sort: sortOrder,
      condition: cond,
      resetViewMode: true,
    });
  }

  function handlePeriodPrev() {
    if (!activeQuery && activeCondition === 'all') return;
    const newOffset = activeOffset + 1;
    setActiveOffset(newOffset);
    onApplySearch({
      query: activeQuery,
      since: activeSince,
      target: activeTarget,
      offset: newOffset,
      sort: sortOrder,
      condition: activeCondition,
      resetViewMode: true,
    });
  }

  function handlePeriodNext() {
    if ((!activeQuery && activeCondition === 'all') || activeOffset <= 0) return;
    const newOffset = activeOffset - 1;
    setActiveOffset(newOffset);
    onApplySearch({
      query: activeQuery,
      since: activeSince,
      target: activeTarget,
      offset: newOffset,
      sort: sortOrder,
      condition: activeCondition,
      resetViewMode: true,
    });
  }

  function handleSearchClear() {
    setSearchQueryInput('');
    setSearchConditionInput('all');
    setActiveQuery('');
    setActiveCondition('all');
    setActiveOffset(0);
    onApplySearch({
      query: '',
      since: activeSince,
      target: activeTarget,
      offset: 0,
      sort: sortOrder,
      condition: 'all',
      resetViewMode: true,
    });
  }

  function toggleSearchPanel() {
    if (showSearchPanel) {
      setShowSearchPanel(false);
      if (activeQuery || (activeCondition && activeCondition !== 'all') || activeOffset !== 0) {
        handleSearchClear();
      }
    } else {
      setShowSearchPanel(true);
    }
  }

  function handleSortChange(newSort: SortOrder) {
    if (newSort === sortOrder) return;
    setSortOrder(newSort);
    onApplySearch({
      query: activeQuery,
      since: activeSince,
      target: activeTarget,
      offset: activeOffset,
      sort: newSort,
      condition: activeCondition,
      resetViewMode: false,
    });
  }

  return {
    showSearchPanel,
    setShowSearchPanel,
    toggleSearchPanel,
    searchQueryInput,
    setSearchQueryInput,
    searchSinceInput,
    setSearchSinceInput,
    searchTargetInput,
    setSearchTargetInput,
    searchConditionInput,
    setSearchConditionInput,
    activeQuery,
    activeSince,
    activeTarget,
    activeOffset,
    activeCondition,
    sortOrder,
    setSortOrder,
    sortSupported,
    setSortSupported,
    handleSearchSubmit,
    handlePeriodPrev,
    handlePeriodNext,
    handleSearchClear,
    handleSortChange,
    resetSearchState,
  };
}
