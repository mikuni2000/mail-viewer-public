'use client';

import React from 'react';

export interface FlagIconProps {
  flagged: boolean;
  size?: number;
  strokeWidth?: number;
  className?: string;
}

export function FlagIcon({
  flagged,
  size = 18,
  strokeWidth = 2,
  className = '',
}: FlagIconProps) {
  const poleWidth = Math.max(strokeWidth + 0.8, 2.8);

  return (
    <svg
      viewBox="0 0 24 24"
      width={size}
      height={size}
      fill="none"
      stroke="currentColor"
      strokeLinecap="round"
      strokeLinejoin="round"
      className={className}
      aria-hidden="true"
    >
      {/* 三角旗 */}
      <polygon
        points="6 4 19 8.5 6 13"
        fill={flagged ? 'currentColor' : 'none'}
        stroke="currentColor"
        strokeWidth={strokeWidth}
        strokeLinejoin="round"
      />
      {/* 太めのポール */}
      <line
        x1="6"
        y1="1.5"
        x2="6"
        y2="19.5"
        stroke="currentColor"
        strokeWidth={poleWidth}
      />
      {/* 小さい台座（スタンドベース） */}
      <ellipse
        cx="6"
        cy="20.5"
        rx="3.5"
        ry="1.5"
        fill={flagged ? 'currentColor' : 'none'}
        stroke="currentColor"
        strokeWidth={strokeWidth}
      />
    </svg>
  );
}

// 既存コードとの互換性のためのエイリアス
export const StarIcon = FlagIcon;
export type StarIconProps = FlagIconProps;
