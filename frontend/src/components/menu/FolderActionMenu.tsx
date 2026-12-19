'use client';

import React, { useState, useRef, useEffect } from 'react';
import {
  FolderInfo,
  isSystemFolder,
  isSentOrDraftsFolder,
  isTrashFolder,
  formatFolderDisplayName,
} from '../../types/mail';
import { FolderIcon, PlusIcon, EditIcon, TrashIcon } from '../common/FolderIcon';
import { useMenuDismiss } from '../../hooks/useMenuDismiss';
import { MenuItem } from '../common/MenuItem';
import {
  ChevronDownIcon,
  DispatchIcon,
  MarkReadIcon,
  MarkUnreadIcon,
  SlidersIcon,
  UploadIcon,
} from '../common/MailIcons';

export interface FolderActionMenuProps {
  currentFolder: string;
  folders: FolderInfo[];
  newMailFolders?: string[];
  onSelectFolder?: (folder: string) => void;
  onOpenCreate: () => void;
  onOpenRename: () => void;
  onDelete: () => void;
  onDispatchAll?: () => void;
  onEmptyFolder?: () => void;
  onMarkAllSeen?: (seen: boolean) => void;
  onUploadEml?: (file: File) => void;
  onOpenSortRules?: () => void;
  isMobile?: boolean;
}

export function FolderActionMenu({
  currentFolder,
  folders,
  newMailFolders = [],
  onSelectFolder,
  onOpenCreate,
  onOpenRename,
  onDelete,
  onDispatchAll,
  onEmptyFolder,
  onMarkAllSeen,
  onUploadEml,
  onOpenSortRules,
  isMobile = false,
}: FolderActionMenuProps) {
  const [isFolderListOpen, setIsFolderListOpen] = useState(false);
  const [isOpsMenuOpen, setIsOpsMenuOpen] = useState(false);
  const [dropdownMaxWidth, setDropdownMaxWidth] = useState<string>('calc(100vw - 16px)');

  const folderListRef = useRef<HTMLDivElement>(null);
  const opsMenuRef = useRef<HTMLDivElement>(null);
  const emlInputRef = useRef<HTMLInputElement>(null);

  // ドロップダウンを開く際、画面右端からはみ出さない最大幅を算出
  useEffect(() => {
    if (!isFolderListOpen || !folderListRef.current) return;
    const updateMaxWidth = () => {
      if (!folderListRef.current) return;
      const rect = folderListRef.current.getBoundingClientRect();
      const available = Math.max(180, Math.floor(window.innerWidth - rect.left - 10));
      setDropdownMaxWidth(`${available}px`);
    };
    updateMaxWidth();
    window.addEventListener('resize', updateMaxWidth);
    return () => window.removeEventListener('resize', updateMaxWidth);
  }, [isFolderListOpen]);

  // 現在のフォルダー情報
  const currentFolderInfo = folders.find((f) => f.fullName === currentFolder);
  const isSystem = isSystemFolder(currentFolder, currentFolderInfo?.role);
  const isDisallowBatch =
    isSentOrDraftsFolder(currentFolder, currentFolderInfo?.role) ||
    isTrashFolder(currentFolder, currentFolderInfo?.role);
  const msgCount = currentFolderInfo?.messageCount ?? 0;
  const hasEmails = msgCount > 0;
  const currentDisplayName = formatFolderDisplayName(currentFolder, currentFolderInfo?.role);
  const currentHasUnread = (currentFolderInfo?.unreadCount ?? 0) > 0;

  // 通数サフィックス: (未読数/通数) または (通数)
  let currentCountSuffix = '';
  if (currentFolderInfo?.messageCount != null) {
    if (currentHasUnread) {
      currentCountSuffix = ` (${currentFolderInfo.unreadCount}/${currentFolderInfo.messageCount})`;
    } else {
      currentCountSuffix = ` (${currentFolderInfo.messageCount})`;
    }
  }

  // 外側クリックまたは Escape キーでメニューを閉じる
  useMenuDismiss({
    isOpen: isFolderListOpen,
    onClose: () => setIsFolderListOpen(false),
    refs: [folderListRef],
  });
  useMenuDismiss({
    isOpen: isOpsMenuOpen,
    onClose: () => setIsOpsMenuOpen(false),
    refs: [opsMenuRef],
  });

  const hasCurrentNewMail = newMailFolders.includes(currentFolder);
  const renderFolderIconWithBadge = (
    folderName: string,
    role: FolderInfo['role'],
    showBadge: boolean,
    className?: string
  ) => (
    <span
      className={className}
      style={{ position: 'relative', flexShrink: 0, display: 'inline-flex', alignItems: 'center' }}
    >
      <FolderIcon folderName={folderName} role={role} size={16} />
      {showBadge && (
        <span
          style={{
            position: 'absolute',
            top: '-2px',
            right: '-3px',
            width: '7px',
            height: '7px',
            borderRadius: '50%',
            backgroundColor: 'var(--primary, #2563eb)',
            boxShadow: '0 0 0 1.5px var(--bg-card)',
          }}
          aria-hidden="true"
        />
      )}
    </span>
  );

  const deleteDisabled = isSystem || hasEmails;
  const deleteTitle = isSystem
    ? 'システムフォルダーは削除できません'
    : hasEmails
    ? `フォルダー内にメールが存在するため削除できません（${msgCount}件）`
    : `フォルダー「${currentDisplayName}」を削除`;

  return (
    <div
      style={{
        display: 'flex',
        alignItems: 'center',
        gap: '4px',
        flex: 1,
        minWidth: 0,
        width: '100%',
      }}
    >
      {/* EMLファイルをアップロード（メニュー閉鎖でアンマウントされないよう外側に配置） */}
      <input
        ref={emlInputRef}
        type="file"
        accept=".eml,message/rfc822"
        style={{ display: 'none' }}
        onChange={(e) => {
          const file = e.target.files?.[0];
          e.target.value = '';
          if (file) {
            onUploadEml?.(file);
          }
        }}
      />

      {/* 1. フォルダー切り替えピル（専用セレクトボックス） */}
      <div
        ref={folderListRef}
        style={{
          position: 'relative',
          display: 'flex',
          flex: 1,
          minWidth: 0,
        }}
      >
        <button
          type="button"
          className="btn-folder-manage-pill"
          onClick={() => {
            setIsOpsMenuOpen(false);
            setIsFolderListOpen((prev) => !prev);
          }}
          title={`フォルダー: ${currentDisplayName}${currentCountSuffix}（クリックで切り替え）`}
          aria-haspopup="true"
          aria-expanded={isFolderListOpen}
          style={{
            width: '100%',
            maxWidth: '100%',
            minWidth: 0,
            flex: 1,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'flex-start',
            gap: '6px',
            padding: '4px 10px',
          }}
        >
          {renderFolderIconWithBadge(currentFolder, currentFolderInfo?.role, hasCurrentNewMail, 'btn-icon')}
          <span
            style={{
              overflow: 'hidden',
              textOverflow: 'ellipsis',
              whiteSpace: 'nowrap',
              minWidth: 0,
              flex: 1,
              fontWeight: currentHasUnread ? 700 : 500,
              textAlign: 'left',
            }}
          >
            {currentDisplayName}
            {currentCountSuffix && (
              <span
                style={{
                  marginLeft: '4px',
                  fontWeight: currentHasUnread ? 700 : 400,
                  color: 'inherit',
                  fontSize: '0.82rem',
                }}
              >
                {currentCountSuffix.trim()}
              </span>
            )}
          </span>
          <span
            className="btn-arrow"
            style={{
              marginLeft: 'auto',
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
              flexShrink: 0,
              color: 'var(--text-muted)',
              transition: 'transform 0.15s ease',
              transform: isFolderListOpen ? 'rotate(180deg)' : 'none',
            }}
            aria-hidden="true"
          >
            <ChevronDownIcon size={10} />
          </span>
        </button>

        {/* フォルダー一覧ドロップダウン（切り替え専用） */}
        {isFolderListOpen && (
          <div
            className="action-menu-dropdown"
            style={{
              position: 'absolute',
              top: 'calc(100% + 4px)',
              left: 0,
              minWidth: '100%',
              width: 'max-content',
              maxWidth: dropdownMaxWidth,
              boxSizing: 'border-box',
              maxHeight: isMobile ? 'calc(100dvh - 80px)' : 'min(75vh, 640px)',
              zIndex: 100,
              padding: '4px 0',
              display: 'flex',
              flexDirection: 'column',
              overflowX: 'hidden',
              overflowY: 'auto',
            }}
          >
            {folders.map((f) => {
              const isSelected = f.fullName === currentFolder;
              const hasUnread = (f.unreadCount ?? 0) > 0;
              const name = formatFolderDisplayName(f.fullName, f.role);
              return (
                <button
                  key={f.fullName}
                  type="button"
                  className={`action-menu-item ${isSelected ? 'active' : ''}`}
                  disabled={!f.holdsMessages}
                  title={
                    f.messageCount != null
                      ? `${name} ${hasUnread ? `(${f.unreadCount}/${f.messageCount})` : `(${f.messageCount})`}`
                      : name
                  }
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'flex-start',
                    gap: '6px',
                    padding: '7px 12px',
                    fontWeight: hasUnread ? 700 : isSelected ? 600 : 400,
                    boxSizing: 'border-box',
                    width: '100%',
                    minWidth: 0,
                  }}
                  onClick={() => {
                    setIsFolderListOpen(false);
                    if (!isSelected && onSelectFolder) {
                      onSelectFolder(f.fullName);
                    }
                  }}
                >
                  {renderFolderIconWithBadge(
                    f.fullName,
                    f.role,
                    newMailFolders.includes(f.fullName)
                  )}
                  <span
                    style={{
                      overflow: 'hidden',
                      textOverflow: 'ellipsis',
                      whiteSpace: 'nowrap',
                      minWidth: 0,
                      flex: 1,
                      textAlign: 'left',
                    }}
                  >
                    {name}
                    {f.messageCount != null && (
                      <span
                        style={{
                          fontSize: '0.82rem',
                          color: 'inherit',
                          marginLeft: '4px',
                          fontWeight: hasUnread ? 700 : 400,
                        }}
                      >
                        {hasUnread
                          ? `(${f.unreadCount}/${f.messageCount})`
                          : `(${f.messageCount})`}
                      </span>
                    )}
                  </span>
                </button>
              );
            })}
          </div>
        )}
      </div>

      {/* 2. フォルダー操作メニューボタン（⋮） */}
      <div
        ref={opsMenuRef}
        style={{
          position: 'relative',
          display: 'inline-flex',
          alignItems: 'center',
          flexShrink: 0,
        }}
      >
        <button
          type="button"
          onClick={() => {
            setIsFolderListOpen(false);
            setIsOpsMenuOpen((prev) => !prev);
          }}
          className="btn-folder-ops-menu"
          title="フォルダー操作メニュー"
          aria-label="フォルダー操作メニュー"
          aria-haspopup="true"
          aria-expanded={isOpsMenuOpen}
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            justifyContent: 'center',
            width: '30px',
            borderRadius: '6px',
            border: '1px solid var(--border-color, #cbd5e1)',
            backgroundColor: 'var(--bg-card, #ffffff)',
            color: 'var(--text-secondary, #475569)',
            cursor: 'pointer',
            padding: 0,
            fontSize: '1.15rem',
            lineHeight: 1,
          }}
        >
          ⋮
        </button>

        {isOpsMenuOpen && (
          <div
            className="action-menu-dropdown"
            style={{
              position: 'absolute',
              top: 'calc(100% + 4px)',
              left: 'auto',
              right: 0,
              width: 'max-content',
              maxWidth: '90vw',
              boxSizing: 'border-box',
              zIndex: 110,
              padding: '6px 0',
              display: 'flex',
              flexDirection: 'column',
              boxShadow: '0 10px 25px -5px rgba(0, 0, 0, 0.25), 0 8px 10px -6px rgba(0, 0, 0, 0.2)',
              borderRadius: '8px',
            }}
          >
            {/* 1. フォルダー全件操作グループ */}
            <div style={{ width: '100%', boxSizing: 'border-box' }}>
              {/* すべて既読にする */}
              <MenuItem
                icon={<MarkReadIcon size={16} />}
                label="すべて既読にする"
                truncateLabel
                disabled={msgCount === 0 || !currentHasUnread}
                title={
                  msgCount === 0
                    ? 'フォルダー内にメールがありません'
                    : !currentHasUnread
                    ? '未読メールはありません'
                    : 'このフォルダーのメールをすべて既読にする'
                }
                style={{
                  padding: '7px 12px',
                  width: '100%',
                  minWidth: 0,
                  boxSizing: 'border-box',
                  textAlign: 'left',
                  cursor: msgCount === 0 || !currentHasUnread ? 'not-allowed' : 'pointer',
                  opacity: msgCount === 0 || !currentHasUnread ? 0.5 : 1,
                }}
                onClick={() => {
                  if (msgCount === 0 || !currentHasUnread) return;
                  setIsOpsMenuOpen(false);
                  onMarkAllSeen?.(true);
                }}
              />

              {/* すべて未読にする */}
              <MenuItem
                icon={<MarkUnreadIcon size={16} />}
                label="すべて未読にする"
                truncateLabel
                disabled={msgCount === 0}
                title={
                  msgCount === 0
                    ? 'フォルダー内にメールがありません'
                    : 'このフォルダーのメールをすべて未読にする'
                }
                style={{
                  padding: '7px 12px',
                  width: '100%',
                  minWidth: 0,
                  boxSizing: 'border-box',
                  textAlign: 'left',
                  cursor: msgCount === 0 ? 'not-allowed' : 'pointer',
                  opacity: msgCount === 0 ? 0.5 : 1,
                }}
                onClick={() => {
                  if (msgCount === 0) return;
                  setIsOpsMenuOpen(false);
                  onMarkAllSeen?.(false);
                }}
              />

              <MenuItem
                icon={<DispatchIcon size={16} />}
                label="すべて振り分け..."
                truncateLabel
                disabled={isDisallowBatch || msgCount === 0}
                title={
                  isDisallowBatch
                    ? 'このフォルダーでは一括振り分けできません'
                    : msgCount === 0
                    ? 'フォルダー内にメールがありません'
                    : `このフォルダーのメール（${msgCount}件）をすべて振り分ける`
                }
                style={{
                  padding: '7px 12px',
                  width: '100%',
                  minWidth: 0,
                  boxSizing: 'border-box',
                  textAlign: 'left',
                  cursor: isDisallowBatch || msgCount === 0 ? 'not-allowed' : 'pointer',
                  opacity: isDisallowBatch || msgCount === 0 ? 0.5 : 1,
                }}
                onClick={() => {
                  if (isDisallowBatch || msgCount === 0) return;
                  setIsOpsMenuOpen(false);
                  onDispatchAll?.();
                }}
              />

              {/* 振り分け設定 */}
              {onOpenSortRules && (
                <MenuItem
                  icon={<SlidersIcon size={16} />}
                  label="振り分け設定..."
                  truncateLabel
                  disabled={isDisallowBatch}
                  title={
                    isDisallowBatch
                      ? 'このフォルダーは振り分け対象外です'
                      : '振り分けルールの設定・テスト・分析を開く'
                  }
                  style={{
                    padding: '7px 12px',
                    width: '100%',
                    minWidth: 0,
                    boxSizing: 'border-box',
                    textAlign: 'left',
                    cursor: isDisallowBatch ? 'not-allowed' : 'pointer',
                    opacity: isDisallowBatch ? 0.5 : 1,
                  }}
                  onClick={() => {
                    if (isDisallowBatch) return;
                    setIsOpsMenuOpen(false);
                    onOpenSortRules();
                  }}
                />
              )}

              <MenuItem
                icon={<TrashIcon size={16} />}
                label="すべてごみ箱へ移動..."
                truncateLabel
                danger
                disabled={isDisallowBatch || msgCount === 0}
                title={
                  isDisallowBatch
                    ? 'このフォルダーは空にできません'
                    : msgCount === 0
                    ? 'フォルダー内にメールがありません'
                    : `このフォルダーのメール（${msgCount}件）をごみ箱へ移動する`
                }
                style={{
                  padding: '7px 12px',
                  width: '100%',
                  minWidth: 0,
                  boxSizing: 'border-box',
                  textAlign: 'left',
                  cursor: isDisallowBatch || msgCount === 0 ? 'not-allowed' : 'pointer',
                  opacity: isDisallowBatch || msgCount === 0 ? 0.5 : 1,
                }}
                onClick={() => {
                  if (isDisallowBatch || msgCount === 0) return;
                  setIsOpsMenuOpen(false);
                  onEmptyFolder?.();
                }}
              />

              {/* EMLファイルをアップロード */}
              <MenuItem
                icon={<UploadIcon size={16} />}
                label="emlをアップロード..."
                truncateLabel
                title={`「${currentDisplayName}」へ .eml ファイルをアップロード`}
                style={{
                  padding: '7px 12px',
                  width: '100%',
                  minWidth: 0,
                  boxSizing: 'border-box',
                  textAlign: 'left',
                  cursor: 'pointer',
                }}
                onClick={() => {
                  setIsOpsMenuOpen(false);
                  emlInputRef.current?.click();
                }}
              />
            </div>

            {/* 区切り線 */}
            <div className="action-menu-divider" style={{ margin: '4px 0' }} />

            {/* 2. フォルダー管理グループ */}
            <div style={{ width: '100%', boxSizing: 'border-box' }}>
              {/* 新規フォルダー作成 */}
              <MenuItem
                icon={<PlusIcon size={16} />}
                label="新規フォルダー作成..."
                truncateLabel
                title="新規フォルダー作成..."
                style={{
                  padding: '7px 12px',
                  width: '100%',
                  minWidth: 0,
                  boxSizing: 'border-box',
                  textAlign: 'left',
                }}
                onClick={() => {
                  setIsOpsMenuOpen(false);
                  onOpenCreate();
                }}
              />

              {/* フォルダー名変更 */}
              <MenuItem
                icon={<EditIcon size={16} />}
                label="フォルダー名変更..."
                truncateLabel
                disabled={isSystem}
                title={
                  isSystem
                    ? 'システムフォルダーの名前は変更できません'
                    : `「${currentDisplayName}」の名前を変更`
                }
                style={{
                  padding: '7px 12px',
                  width: '100%',
                  minWidth: 0,
                  boxSizing: 'border-box',
                  textAlign: 'left',
                }}
                onClick={() => {
                  if (isSystem) return;
                  setIsOpsMenuOpen(false);
                  onOpenRename();
                }}
              />

              {/* フォルダー削除 */}
              <MenuItem
                icon={<TrashIcon size={16} />}
                label="フォルダー削除"
                truncateLabel
                danger
                disabled={deleteDisabled}
                title={deleteTitle}
                style={{
                  padding: '7px 12px',
                  width: '100%',
                  minWidth: 0,
                  boxSizing: 'border-box',
                  textAlign: 'left',
                }}
                onClick={() => {
                  if (deleteDisabled) return;
                  setIsOpsMenuOpen(false);
                  onDelete();
                }}
              />
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
