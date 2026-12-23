'use client';

import React from 'react';
import { formatPeriodRange, SearchCondition } from '../../types/mail';

export interface SearchPanelProps {
  idPrefix: string;
  showSearchPanel: boolean;
  activeQuery: string;
  activeSince: string;
  activeOffset: number;
  activeCondition?: SearchCondition | string;
  searchQueryInput: string;
  searchSinceInput: string;
  searchTargetInput: 'header' | 'from' | 'subject' | 'body';
  searchConditionInput?: SearchCondition | string;
  isSentOrDraft?: boolean;
  emailsLoading: boolean;
  onSearchQueryChange: (val: string) => void;
  onSearchSinceChange: (val: string) => void;
  onSearchTargetChange: (val: 'header' | 'from' | 'subject' | 'body') => void;
  onSearchConditionChange?: (val: SearchCondition) => void;
  onSearchSubmit: () => void;
  onSearchClear: () => void;
  onPeriodPrev: () => void;
  onPeriodNext: () => void;
  containerStyle?: React.CSSProperties;
}

export function SearchPanel({
  idPrefix,
  showSearchPanel,
  activeQuery,
  activeSince,
  activeOffset,
  activeCondition = 'all',
  searchQueryInput,
  searchSinceInput,
  searchTargetInput,
  searchConditionInput = 'all',
  isSentOrDraft = false,
  emailsLoading,
  onSearchQueryChange,
  onSearchSinceChange,
  onSearchTargetChange,
  onSearchConditionChange,
  onSearchSubmit,
  onSearchClear,
  onPeriodPrev,
  onPeriodNext,
  containerStyle,
}: SearchPanelProps) {
  const isSearchActive = Boolean(activeQuery || (activeCondition && activeCondition !== 'all'));
  const senderOrRecipient = isSentOrDraft ? '宛先' : '差出人';

  if (!showSearchPanel && !isSearchActive) {
    return null;
  }

  const isSubmitDisabled = emailsLoading || (!searchQueryInput.trim() && searchConditionInput === 'all');

  return (
    <div className="search-container" style={containerStyle}>
      {showSearchPanel && (
        <>
          <div className="search-form-row">
            <div className="search-input-box">
              <input
                type="text"
                className="search-input"
                placeholder={
                  searchTargetInput === 'body'
                    ? `題名・${senderOrRecipient}・本文を検索...`
                    : searchTargetInput === 'from'
                      ? `${senderOrRecipient}を検索...`
                      : searchTargetInput === 'subject'
                        ? '題名を検索...'
                        : `題名・${senderOrRecipient}を検索...`
                }
                value={searchQueryInput}
                onChange={(e) => onSearchQueryChange(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter') onSearchSubmit();
                }}
                disabled={emailsLoading}
              />
              {searchQueryInput && (
                <button
                  type="button"
                  className="btn-search-clear"
                  onClick={onSearchClear}
                  title="検索文字をクリア"
                >
                  ×
                </button>
              )}
            </div>
            <button
              type="button"
              className="btn-search-submit"
              onClick={onSearchSubmit}
              disabled={isSubmitDisabled}
            >
              検索
            </button>
          </div>

          <div className="search-filter-row">
            <div className="search-filter-group">
              <select
                id={`${idPrefix}-search-target`}
                className="search-target-select"
                value={searchTargetInput}
                onChange={(e) => onSearchTargetChange(e.target.value as 'header' | 'from' | 'subject' | 'body')}
                disabled={emailsLoading}
                title="検索対象（「検索」ボタンで実行）"
              >
                <option value="header">題名・{senderOrRecipient}</option>
                <option value="from">{senderOrRecipient}</option>
                <option value="subject">題名</option>
                <option value="body">本文も含む(低速)</option>
              </select>
            </div>

            <div className="search-filter-group">
              <select
                id={`${idPrefix}-search-since`}
                className="search-since-select"
                value={searchSinceInput}
                onChange={(e) => onSearchSinceChange(e.target.value)}
                disabled={emailsLoading}
                title="検索対象期間（「検索」ボタンで実行）"
              >
                <option value="1m">直近1ヶ月</option>
                <option value="3m">直近3ヶ月</option>
                <option value="6m">直近半年</option>
                <option value="1y">直近1年</option>
                <option value="all">全期間</option>
              </select>
            </div>

            <div className="search-filter-group">
              <select
                id={`${idPrefix}-search-condition`}
                className="search-condition-select"
                value={searchConditionInput}
                onChange={(e) => onSearchConditionChange?.(e.target.value as SearchCondition)}
                disabled={emailsLoading}
                title="条件指定（「検索」ボタンで実行）"
              >
                <option value="all">条件なし</option>
                <option value="starred">フラグ付き</option>
                <option value="unread">未読のみ</option>
                <option value="read">既読のみ</option>
              </select>
            </div>
          </div>
        </>
      )}

      {/* 検索中バナー */}
      {isSearchActive && (
        <div className="search-active-banner">
          <div className="search-active-banner-row">
            <span className="search-active-text">
              {formatPeriodRange(activeSince, activeOffset)}
            </span>
            {activeSince !== 'all' && (
              <div className="search-active-actions">
                <div className="period-nav-group">
                  <button
                    type="button"
                    className="btn-period-nav"
                    onClick={onPeriodPrev}
                    disabled={emailsLoading}
                    title="さらに過去の期間を検索"
                  >
                    前の期間
                  </button>
                  <button
                    type="button"
                    className="btn-period-nav"
                    onClick={onPeriodNext}
                    disabled={emailsLoading || activeOffset === 0}
                    title="直近の期間へ戻る"
                  >
                    次の期間
                  </button>
                </div>
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
}

