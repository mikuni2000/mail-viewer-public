import React, { useEffect, useRef } from 'react';
import { Menu } from '../common/Menu';
import { MenuItem } from '../common/MenuItem';
import {
  DispatchIcon,
  MarkReadIcon,
  MarkUnreadIcon,
  MoveFolderIcon,
  TrashIcon,
} from '../common/MailIcons';

export interface MailContextMenuProps {
  position: { x: number; y: number } | null;
  checkedCount: number;
  onMarkSeen: (seen: boolean) => void;
  onDelete: () => void;
  onOpenMove?: () => void;
  onDispatch?: () => void;
  canDispatch?: boolean;
  isTrash?: boolean;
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
  const isOpen = Boolean(position) && checkedCount > 0;
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  // 開いた位置のメールから離れてしまうため、スクロール・リサイズで閉じる
  useEffect(() => {
    if (!isOpen) return;
    const handleClose = () => onCloseRef.current();
    window.addEventListener('resize', handleClose);
    window.addEventListener('scroll', handleClose, true);
    return () => {
      window.removeEventListener('resize', handleClose);
      window.removeEventListener('scroll', handleClose, true);
    };
  }, [isOpen]);

  return (
    <Menu
      isOpen={isOpen}
      onOpenChange={(open) => {
        if (!open) onClose();
      }}
      position={position}
      sideOffset={0}
      ariaLabel="メール操作コンテキストメニュー"
    >
      <MenuItem
        icon={<MarkReadIcon size={15} />}
        label="既読にする"
        onClick={() => onMarkSeen(true)}
      />
      <MenuItem
        icon={<MarkUnreadIcon size={15} />}
        label="未読にする"
        onClick={() => onMarkSeen(false)}
      />
      {onDispatch && canDispatch && (
        <MenuItem icon={<DispatchIcon size={15} />} label="振り分け" onClick={onDispatch} />
      )}
      {onOpenMove && (
        <MenuItem
          icon={<MoveFolderIcon size={15} />}
          label="別フォルダーに移動..."
          onClick={onOpenMove}
        />
      )}
      <MenuItem
        icon={<TrashIcon size={15} />}
        label={isTrash ? '完全に削除する' : 'ごみ箱へ移動'}
        danger
        onClick={onDelete}
      />
    </Menu>
  );
}
