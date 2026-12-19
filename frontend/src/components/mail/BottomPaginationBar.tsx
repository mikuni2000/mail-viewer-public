'use client';

import React from 'react';

export interface BottomPaginationBarProps {
  currentPage: number;
  totalPages: number;
  totalMessages?: number;
  pageSize?: number;
  hasPrevious: boolean;
  hasNext: boolean;
  emailsLoading: boolean;
  emailsStreaming?: boolean;
  onGoToPage: (page: number) => void;
}

export function BottomPaginationBar({
  currentPage,
  totalPages,
  totalMessages = 0,
  pageSize = 50,
  hasPrevious,
  hasNext,
  emailsLoading,
  emailsStreaming = false,
  onGoToPage,
}: BottomPaginationBarProps) {
  if (totalPages <= 1 || emailsLoading || emailsStreaming) {
    return null;
  }

  return (
    <div className="bottom-pagination-container">
      <button
        type="button"
        className="btn-page-nav"
        onClick={() => onGoToPage(currentPage - 1)}
        disabled={!hasPrevious}
        title="前のページへ"
      >
        &lt; 前へ
      </button>

      <div className="pagination-select-wrapper">
        <select
          className="pagination-page-select"
          value={currentPage}
          onChange={(e) => onGoToPage(Number(e.target.value))}
          title="移動先ページを選択"
        >
          {Array.from({ length: totalPages }, (_, i) => i + 1).map((p) => {
            const start = (p - 1) * pageSize + 1;
            const end = totalMessages > 0 ? Math.min(p * pageSize, totalMessages) : p * pageSize;
            const label =
              totalMessages > 0 ? `${start}-${end}` : `${p} / ${totalPages}`;
            return (
              <option key={p} value={p}>
                {label}
              </option>
            );
          })}
        </select>
      </div>

      <button
        type="button"
        className="btn-page-nav"
        onClick={() => onGoToPage(currentPage + 1)}
        disabled={!hasNext}
        title="次のページへ"
      >
        次へ &gt;
      </button>
    </div>
  );
}

