'use client';

import React from 'react';
import { DispatchIcon, MoveFolderIcon, TrashIcon } from '../common/MailIcons';

export interface MailListSubToolbarProps {
  isMobile?: boolean;
  isAllChecked: boolean;
  isPartiallyChecked: boolean;
  checkedCount: number;
  isSentOrDraft: boolean;
  isTrash: boolean;
  totalMessages: number;
  startItem: number;
  endItem: number;
  currentPage: number;
  hasPrevious: boolean;
  hasNext: boolean;
  emailsLoading: boolean;
  emailsStreaming: boolean;
  onSelectAll: () => void;
  onDispatch: () => void;
  onOpenMove: () => void;
  onDelete: () => void;
  onGoToPage: (page: number) => void;
}

export function MailListSubToolbar({
  isMobile = false,
  isAllChecked,
  isPartiallyChecked,
  checkedCount,
  isSentOrDraft,
  isTrash,
  totalMessages,
  startItem,
  endItem,
  currentPage,
  hasPrevious,
  hasNext,
  emailsLoading,
  emailsStreaming,
  onSelectAll,
  onDispatch,
  onOpenMove,
  onDelete,
  onGoToPage,
}: MailListSubToolbarProps) {
  const actionButtons = (
    <>
      <input
        type="checkbox"
        className="custom-checkbox"
        style={{ marginRight: isMobile ? '4px' : '8px' }}
        checked={isAllChecked}
        ref={(input) => {
          if (input) input.indeterminate = isPartiallyChecked;
        }}
        onChange={onSelectAll}
        title="すべて選択 / 解除"
      />
      {!isSentOrDraft && !isTrash && (
        <button
          type="button"
          className="dispatch-btn"
          disabled={checkedCount === 0}
          onClick={(e) => {
            if (isMobile) e.currentTarget.blur();
            onDispatch();
          }}
          title={checkedCount > 0 ? `振り分け (${checkedCount}件)` : '振り分け'}
          aria-label="振り分け"
        >
          <DispatchIcon />
          <span className="toolbar-action-label">振り分け</span>
        </button>
      )}
      {!isSentOrDraft && (
        <button
          type="button"
          className="move-btn"
          disabled={checkedCount === 0}
          onClick={(e) => {
            if (isMobile) e.currentTarget.blur();
            if (checkedCount === 0) return;
            onOpenMove();
          }}
          title={checkedCount > 0 ? `フォルダーへ移動 (${checkedCount}件)` : 'フォルダーへ移動'}
          aria-label="フォルダーへ移動"
        >
          <MoveFolderIcon />
          <span className="toolbar-action-label">移動</span>
        </button>
      )}
      <button
        type="button"
        className="delete-btn"
        disabled={checkedCount === 0}
        onClick={(e) => {
          if (isMobile) e.currentTarget.blur();
          onDelete();
        }}
        title={
          isTrash
            ? checkedCount > 0
              ? `完全に削除 (${checkedCount}件)`
              : '完全に削除（元に戻せません）'
            : checkedCount > 0
              ? `ごみ箱へ移動 (${checkedCount}件)`
              : 'ごみ箱へ移動'
        }
        aria-label={isTrash ? '完全に削除' : 'ごみ箱へ移動'}
      >
        <TrashIcon />
        <span className="toolbar-action-label">削除</span>
      </button>
    </>
  );

  const countText =
    totalMessages > 0
      ? `${startItem}-${endItem}/${totalMessages}`
      : emailsLoading || emailsStreaming
        ? ''
        : '0';

  const prevBtn = (
    <button
      className="btn-page"
      onClick={() => onGoToPage(currentPage - 1)}
      disabled={!hasPrevious || emailsLoading || emailsStreaming}
      title={isMobile ? '前へ' : '前の50件'}
    >
      &lt; 前へ
    </button>
  );

  const nextBtn = (
    <button
      className="btn-page"
      onClick={() => onGoToPage(currentPage + 1)}
      disabled={!hasNext || emailsLoading || emailsStreaming}
      title={isMobile ? '次へ' : '次の50件'}
    >
      次へ &gt;
    </button>
  );

  if (isMobile) {
    return (
      <div className="mobile-toolbar">
        <div className="mobile-toolbar-left">{actionButtons}</div>
        <div className="mobile-pagination">
          <span className="mobile-count-text">{countText}</span>
        </div>
      </div>
    );
  }

  return (
    <div className="panel-sub-toolbar">
      <div className="toolbar-left" style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
        {actionButtons}
      </div>
      <div className="toolbar-right">
        <span
          className="count-badge"
          title={
            totalMessages > 0
              ? `全 ${totalMessages} 件中 ${startItem} 〜 ${endItem} 件を表示`
              : undefined
          }
        >
          {countText}
        </span>
        <div className="pagination-buttons">
          {prevBtn}
          {nextBtn}
        </div>
      </div>
    </div>
  );
}
