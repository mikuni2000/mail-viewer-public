'use client';

import React from 'react';

export interface MenuItemProps {
  icon?: React.ReactNode;
  label: React.ReactNode;
  onClick?: () => void;
  disabled?: boolean;
  danger?: boolean;
  active?: boolean;
  title?: string;
  className?: string;
  style?: React.CSSProperties;
  truncateLabel?: boolean;
}

/**
 * ドロップダウン／操作メニュー用の共通アイテムボタン。
 */
export function MenuItem({
  icon,
  label,
  onClick,
  disabled = false,
  danger = false,
  active = false,
  title,
  className,
  style,
  truncateLabel = false,
}: MenuItemProps) {
  const classes = [
    'action-menu-item',
    danger ? 'danger' : '',
    active ? 'active' : '',
    className || '',
  ]
    .filter(Boolean)
    .join(' ');

  return (
    <button
      type="button"
      className={classes}
      role="menuitem"
      disabled={disabled}
      title={title}
      onClick={onClick}
      style={{
        display: 'flex',
        alignItems: 'center',
        gap: '8px',
        ...style,
      }}
    >
      {icon && (
        <span style={{ flexShrink: 0, display: 'inline-flex', alignItems: 'center' }}>
          {icon}
        </span>
      )}
      {truncateLabel ? (
        <span
          style={{
            overflow: 'hidden',
            textOverflow: 'ellipsis',
            whiteSpace: 'nowrap',
            minWidth: 0,
            flex: 1,
          }}
        >
          {label}
        </span>
      ) : (
        <span>{label}</span>
      )}
    </button>
  );
}
