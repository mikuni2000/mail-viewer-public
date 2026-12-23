'use client';

import React, { useState, useRef, useEffect } from 'react';
import { useMenuDismiss } from '../../hooks/useMenuDismiss';
import { MenuItem } from '../common/MenuItem';
import {
  DispatchIcon,
  MarkReadIcon,
  MarkUnreadIcon,
  MoveFolderIcon,
  TrashIcon,
} from '../common/MailIcons';

export interface ActionMenuProps {
  checkedCount: number;
  onMarkSeen: (seen: boolean) => void;
  onDelete: () => void;
  onOpenMove?: () => void;
  onDispatch?: () => void;
  canDispatch?: boolean;
  isTrash?: boolean;
}

interface ActionMenuItemsProps extends ActionMenuProps {
  onClose: () => void;
}

function ActionMenuItems({
  onMarkSeen,
  onDelete,
  onOpenMove,
  onDispatch,
  canDispatch = true,
  isTrash = false,
  onClose,
}: ActionMenuItemsProps) {
  return (
    <>
      <MenuItem
        icon={<MarkReadIcon size={15} />}
        label="既読にする"
        onClick={() => {
          onClose();
          onMarkSeen(true);
        }}
      />
      <MenuItem
        icon={<MarkUnreadIcon size={15} />}
        label="未読にする"
        onClick={() => {
          onClose();
          onMarkSeen(false);
        }}
      />
      {onDispatch && canDispatch && (
        <MenuItem
          icon={<DispatchIcon size={15} />}
          label="振り分け"
          onClick={() => {
            onClose();
            onDispatch();
          }}
        />
      )}
      {onOpenMove && (
        <MenuItem
          icon={<MoveFolderIcon size={15} />}
          label="別フォルダーに移動..."
          onClick={() => {
            onClose();
            onOpenMove();
          }}
        />
      )}
      <MenuItem
        icon={<TrashIcon size={15} />}
        label={isTrash ? '完全に削除する' : 'ごみ箱へ移動'}
        danger
        onClick={() => {
          onClose();
          onDelete();
        }}
      />
    </>
  );
}

export function ActionMenu({
  checkedCount,
  onMarkSeen,
  onDelete,
  onOpenMove,
  onDispatch,
  canDispatch = true,
  isTrash = false,
}: ActionMenuProps) {
  const [isOpen, setIsOpen] = useState(false);
  const containerRef = useRef<HTMLDivElement>(null);
  const disabled = checkedCount === 0;

  // 外側クリックまたは Escape キーでメニューを閉じる
  useMenuDismiss({
    isOpen,
    onClose: () => setIsOpen(false),
    refs: [containerRef],
  });

  const buttonTitle = disabled
    ? 'メールを選択して操作を実行'
    : `選択した ${checkedCount} 件のメールを操作`;

  return (
    <div
      className="action-menu-container"
      ref={containerRef}
      style={{ position: 'relative', display: 'inline-flex', alignItems: 'center' }}
    >
      <button
        type="button"
        className="btn-action-menu"
        onClick={() => setIsOpen((prev) => !prev)}
        disabled={disabled}
        title={buttonTitle}
        aria-haspopup="true"
        aria-expanded={isOpen}
      >
        <span>{checkedCount > 0 ? `操作(${checkedCount}件)` : '操作'}</span>
        <span style={{ fontSize: '9px', marginLeft: '4px', opacity: 0.8 }}>▼</span>
      </button>

      {isOpen && !disabled && (
        <div className="action-menu-dropdown">
          <ActionMenuItems
            checkedCount={checkedCount}
            onMarkSeen={onMarkSeen}
            onDelete={onDelete}
            onOpenMove={onOpenMove}
            onDispatch={onDispatch}
            canDispatch={canDispatch}
            isTrash={isTrash}
            onClose={() => setIsOpen(false)}
          />
        </div>
      )}
    </div>
  );
}

export interface MailContextMenuProps extends ActionMenuProps {
  position: { x: number; y: number } | null;
  onClose: () => void;
}

export function MailContextMenu({
  position,
  checkedCount,
  onMarkSeen,
  onDelete,
  onOpenMove,
  onDispatch,
  canDispatch = true,
  isTrash = false,
  onClose,
}: MailContextMenuProps) {
  const menuRef = useRef<HTMLDivElement>(null);
  const [adjustedPos, setAdjustedPos] = useState<{ x: number; y: number } | null>(null);

  useEffect(() => {
    if (!position) {
      setAdjustedPos(null);
      return;
    }
    let x = position.x;
    let y = position.y;
    if (menuRef.current && typeof window !== 'undefined') {
      const rect = menuRef.current.getBoundingClientRect();
      const maxX = window.innerWidth - rect.width - 8;
      const maxY = window.innerHeight - rect.height - 8;
      if (x > maxX) x = Math.max(8, maxX);
      if (y > maxY) y = Math.max(8, maxY);
    }
    setAdjustedPos({ x, y });
  }, [position]);

  useMenuDismiss({
    isOpen: Boolean(position),
    onClose,
    refs: [menuRef],
    closeOnScrollOrResize: true,
  });

  if (!position || checkedCount === 0) return null;

  const displayPos = adjustedPos || position;

  return (
    <div
      ref={menuRef}
      className="action-menu-dropdown mail-context-menu"
      role="menu"
      aria-label="メール操作コンテキストメニュー"
      onContextMenu={(e) => e.preventDefault()}
      style={{
        position: 'fixed',
        top: `${displayPos.y}px`,
        left: `${displayPos.x}px`,
        zIndex: 1000,
      }}
    >
      <ActionMenuItems
        checkedCount={checkedCount}
        onMarkSeen={onMarkSeen}
        onDelete={onDelete}
        onOpenMove={onOpenMove}
        onDispatch={onDispatch}
        canDispatch={canDispatch}
        isTrash={isTrash}
        onClose={onClose}
      />
    </div>
  );
}
