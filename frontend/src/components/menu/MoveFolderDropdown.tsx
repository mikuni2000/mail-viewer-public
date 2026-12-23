'use client';

import React, { useRef } from 'react';
import { FolderInfo, formatFolderDisplayName, isSentOrDraftsFolder } from '../../types/mail';
import { FolderIcon } from '../common/FolderIcon';
import { useMenuDismiss } from '../../hooks/useMenuDismiss';

export interface MoveFolderDropdownProps {
  isOpen: boolean;
  currentFolder: string;
  folders: FolderInfo[];
  triggerRef?: React.RefObject<HTMLElement | null>;
  onSelectFolder: (targetFolder: string) => void;
  onClose: () => void;
}

export function MoveFolderDropdown({
  isOpen,
  currentFolder,
  folders,
  triggerRef,
  onSelectFolder,
  onClose,
}: MoveFolderDropdownProps) {
  const dropdownRef = useRef<HTMLDivElement>(null);

  // 移動可能フォルダー一覧（現在のフォルダー、メール格納不可フォルダー、および送信済み・下書きフォルダーを除外）
  const availableFolders = folders.filter(
    (f) => f.fullName !== currentFolder && f.holdsMessages && !isSentOrDraftsFolder(f.fullName, f.role)
  );

  // 外側クリックで閉じる（トリガーボタンのクリックは除外してトグルを保証）
  useMenuDismiss({
    isOpen,
    onClose,
    refs: [dropdownRef, triggerRef],
  });

  if (!isOpen) return null;

  return (
    <div
      ref={dropdownRef}
      className="action-menu-dropdown move-folder-dropdown"
      style={{
        position: 'absolute',
        top: 'calc(100% + 4px)',
        left: 0,
        minWidth: '220px',
        maxWidth: '300px',
        maxHeight: '320px',
        zIndex: 500,
        backgroundColor: 'var(--bg-card, #ffffff)',
        borderRadius: '8px',
        boxShadow: '0 10px 25px -5px rgba(0, 0, 0, 0.25), 0 8px 10px -6px rgba(0, 0, 0, 0.2)',
        border: '1px solid var(--border-color, #e2e8f0)',
        display: 'flex',
        flexDirection: 'column',
        padding: '6px 0',
        boxSizing: 'border-box',
        animation: 'fadeIn 0.12s ease-out',
      }}
      role="menu"
      aria-label="移動先フォルダー選択メニュー"
    >
      {/* フォルダーリスト */}
      <div style={{ maxHeight: '280px', overflowY: 'auto', padding: '2px 0' }}>
        {availableFolders.length === 0 ? (
          <div
            style={{
              padding: '12px 16px',
              fontSize: '0.82rem',
              color: 'var(--text-muted, #94a3b8)',
              textAlign: 'center',
            }}
          >
            移動可能なフォルダーがありません
          </div>
        ) : (
          availableFolders.map((f) => {
            const displayName = formatFolderDisplayName(f.fullName, f.role);
            return (
              <button
                key={f.fullName}
                type="button"
                className="action-menu-item"
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  gap: '8px',
                  padding: '7px 12px',
                  width: '100%',
                  minWidth: 0,
                  boxSizing: 'border-box',
                  textAlign: 'left',
                  cursor: 'pointer',
                  border: 'none',
                  background: 'transparent',
                }}
                onClick={() => {
                  onSelectFolder(f.fullName);
                  onClose();
                }}
                title={f.fullName}
              >
                <span style={{ flexShrink: 0, display: 'inline-flex', alignItems: 'center' }}>
                  <FolderIcon folderName={f.fullName} role={f.role} size={15} />
                </span>
                <span
                  style={{
                    overflow: 'hidden',
                    textOverflow: 'ellipsis',
                    whiteSpace: 'nowrap',
                    fontSize: '0.85rem',
                    color: 'var(--text-primary, #1e293b)',
                  }}
                >
                  {displayName}
                </span>
              </button>
            );
          })
        )}
      </div>
    </div>
  );
}
