import React from 'react';
import { DispatchIcon, MoveFolderIcon, TrashIcon } from '../common/MailIcons';
import styles from './MailListSubToolbar.module.css';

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
  const selectAllLabel = (
    <label className={styles.selectAll}>
      <input
        type="checkbox"
        className="custom-checkbox"
        checked={isAllChecked}
        ref={(input) => {
          if (input) input.indeterminate = isPartiallyChecked;
        }}
        onChange={onSelectAll}
        title="すべて選択 / 解除"
      />
      {checkedCount === 0 && <span>すべて選択</span>}
    </label>
  );

  const actionButtons = checkedCount > 0 && (
    <>
      {!isSentOrDraft && !isTrash && (
        <button
          type="button"
          className="dispatch-btn"
          onClick={(e) => {
            if (isMobile) e.currentTarget.blur();
            onDispatch();
          }}
          title={`振り分け (${checkedCount}件)`}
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
          onClick={(e) => {
            if (isMobile) e.currentTarget.blur();
            onOpenMove();
          }}
          title={`フォルダーへ移動 (${checkedCount}件)`}
          aria-label="フォルダーへ移動"
        >
          <MoveFolderIcon />
          <span className="toolbar-action-label">移動</span>
        </button>
      )}
      {!isTrash && (
        <button
          type="button"
          className="delete-btn"
          onClick={(e) => {
            if (isMobile) e.currentTarget.blur();
            onDelete();
          }}
          title={`ごみ箱へ移動 (${checkedCount}件)`}
          aria-label="ごみ箱へ移動"
        >
          <TrashIcon />
          <span className="toolbar-action-label">削除</span>
        </button>
      )}
    </>
  );

  // PC版では、開いているメールも選択状態になるため、2 件以上のときだけ選択件数を出す
  const showsSelection = checkedCount > (isMobile ? 0 : 1);
  const countText = showsSelection
    ? `${checkedCount}件選択中`
    : totalMessages > 0
      ? `${startItem}-${endItem}/${totalMessages}`
      : emailsLoading || emailsStreaming
        ? ''
        : '0';

  const prevBtn = (
    <button
      className="btn-page"
      onClick={() => onGoToPage(currentPage - 1)}
      disabled={!hasPrevious || emailsLoading || emailsStreaming}
      title="前の50件"
    >
      &lt; 前へ
    </button>
  );

  const nextBtn = (
    <button
      className="btn-page"
      onClick={() => onGoToPage(currentPage + 1)}
      disabled={!hasNext || emailsLoading || emailsStreaming}
      title="次の50件"
    >
      次へ &gt;
    </button>
  );

  if (isMobile) {
    return (
      <div className="mobile-toolbar">
        <div className="mobile-toolbar-left">
          {selectAllLabel}
          {actionButtons}
        </div>
        <div className="mobile-pagination">
          <span className="mobile-count-text">{countText}</span>
        </div>
      </div>
    );
  }

  return (
    <div className="panel-sub-toolbar">
      <div className="toolbar-left">
        {selectAllLabel}
        {actionButtons}
      </div>
      <div className="toolbar-right">
        <span
          className="count-badge"
          title={
            totalMessages > 0 && !showsSelection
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
