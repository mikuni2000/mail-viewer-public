import React from 'react';
import { Menu } from '@base-ui/react/menu';
import styles from './MenuItem.module.css';

export interface MenuItemProps {
  icon?: React.ReactNode;
  label: React.ReactNode;
  onClick?: () => void;
  disabled?: boolean;
  danger?: boolean;
  title?: string;
  className?: string;
  truncateLabel?: boolean;
}

/**
 * ドロップダウン／操作メニュー用の共通アイテム（Menu の中で使う）。
 */
export function MenuItem({
  icon,
  label,
  onClick,
  disabled = false,
  danger = false,
  title,
  className,
  truncateLabel = false,
}: MenuItemProps) {
  const classes = [
    'action-menu-item',
    styles.item,
    danger ? 'danger' : '',
    className || '',
  ]
    .filter(Boolean)
    .join(' ');

  return (
    <Menu.Item
      className={classes}
      disabled={disabled}
      title={title}
      onClick={onClick}
    >
      {icon && (
        <span className={styles.icon}>
          {icon}
        </span>
      )}
      {truncateLabel ? (
        <span className={styles.truncatedLabel}>
          {label}
        </span>
      ) : (
        <span>{label}</span>
      )}
    </Menu.Item>
  );
}
