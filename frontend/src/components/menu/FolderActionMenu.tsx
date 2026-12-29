import React, { useState, useRef } from 'react';
import { Menu as BaseMenu } from '@base-ui/react/menu';
import {
  FolderInfo,
  isSystemFolder,
  isSentOrDraftsFolder,
  isTrashFolder,
  formatFolderDisplayName,
} from '../../types/mail';
import { FolderIcon, PlusIcon, EditIcon, TrashIcon } from '../common/FolderIcon';
import { Menu } from '../common/Menu';
import { MenuItem } from '../common/MenuItem';
import {
  ChevronDownIcon,
  DispatchIcon,
  MarkReadIcon,
  MarkUnreadIcon,
  SlidersIcon,
  UploadIcon,
} from '../common/MailIcons';
import styles from './FolderActionMenu.module.css';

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

  const emlInputRef = useRef<HTMLInputElement>(null);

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

  const hasCurrentNewMail = newMailFolders.includes(currentFolder);
  const renderFolderIconWithBadge = (
    folderName: string,
    role: FolderInfo['role'] | undefined,
    showBadge: boolean
  ) => (
    <span className={styles.folderIcon}>
      <FolderIcon folderName={folderName} role={role} size={16} />
      {showBadge && (
        <span className={styles.newMailBadge} aria-hidden="true" />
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
    <div className={styles.root}>
      {/* EMLファイルをアップロード（メニュー閉鎖でアンマウントされないよう外側に配置） */}
      <input
        ref={emlInputRef}
        type="file"
        accept=".eml,message/rfc822"
        hidden
        onChange={(e) => {
          const file = e.target.files?.[0];
          e.target.value = '';
          if (file) {
            onUploadEml?.(file);
          }
        }}
      />

      {/* 1. フォルダー切り替えピル（専用セレクトボックス） */}
      <Menu
        isOpen={isFolderListOpen}
        onOpenChange={setIsFolderListOpen}
        className={`action-menu-dropdown ${styles.folderList} ${isMobile ? styles.mobile : ''}`}
        trigger={
          <button
            type="button"
            className={`btn-folder-manage-pill ${styles.folderPill} ${currentHasUnread ? styles.unread : ''}`}
            title={`フォルダー: ${currentDisplayName}${currentCountSuffix}（クリックで切り替え）`}
          >
            {renderFolderIconWithBadge(currentFolder, currentFolderInfo?.role, hasCurrentNewMail)}
            <span className={styles.folderName}>
              {currentDisplayName}
              {currentCountSuffix && (
                <span className={styles.folderCount}>
                  {currentCountSuffix.trim()}
                </span>
              )}
            </span>
            <span className={styles.arrow} aria-hidden="true">
              <ChevronDownIcon size={10} />
            </span>
          </button>
        }
      >
        {folders.map((f) => {
          const isSelected = f.fullName === currentFolder;
          const hasUnread = (f.unreadCount ?? 0) > 0;
          const name = formatFolderDisplayName(f.fullName, f.role);
          return (
            <BaseMenu.Item
              key={f.fullName}
              className={`action-menu-item ${styles.folderItem} ${isSelected ? 'active' : ''} ${hasUnread ? styles.unread : ''}`}
              disabled={!f.holdsMessages}
              aria-current={isSelected || undefined}
              title={
                f.messageCount != null
                  ? `${name} ${hasUnread ? `(${f.unreadCount}/${f.messageCount})` : `(${f.messageCount})`}`
                  : name
              }
              onClick={() => {
                if (!isSelected) onSelectFolder?.(f.fullName);
              }}
            >
              {renderFolderIconWithBadge(
                f.fullName,
                f.role,
                newMailFolders.includes(f.fullName)
              )}
              <span className={styles.folderName}>
                {name}
                {f.messageCount != null && (
                  <span className={styles.folderCount}>
                    {hasUnread
                      ? `(${f.unreadCount}/${f.messageCount})`
                      : `(${f.messageCount})`}
                  </span>
                )}
              </span>
            </BaseMenu.Item>
          );
        })}
      </Menu>

      {/* 2. フォルダー操作メニューボタン（⋮） */}
      <Menu
        isOpen={isOpsMenuOpen}
        onOpenChange={setIsOpsMenuOpen}
        align="end"
        className={`action-menu-dropdown ${styles.opsDropdown}`}
        trigger={
          <button
            type="button"
            className={`btn-folder-ops-menu ${styles.opsButton}`}
            title="フォルダー操作メニュー"
            aria-label="フォルダー操作メニュー"
          >
            ⋮
          </button>
        }
      >
        {/* 1. フォルダー全件操作グループ */}
        <div className={styles.bulkGroup}>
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
            className={styles.opsItem}
            onClick={() => onMarkAllSeen?.(true)}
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
            className={styles.opsItem}
            onClick={() => onMarkAllSeen?.(false)}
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
            className={styles.opsItem}
            onClick={() => onDispatchAll?.()}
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
              className={styles.opsItem}
              onClick={() => onOpenSortRules()}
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
            className={styles.opsItem}
            onClick={() => onEmptyFolder?.()}
          />

          {/* EMLファイルをアップロード */}
          <MenuItem
            icon={<UploadIcon size={16} />}
            label="emlをアップロード..."
            truncateLabel
            title={`「${currentDisplayName}」へ .eml ファイルをアップロード`}
            className={styles.opsItem}
            onClick={() => emlInputRef.current?.click()}
          />
        </div>

        {/* 区切り線 */}
        <div className={`action-menu-divider ${styles.divider}`} />

        {/* 2. フォルダー管理グループ */}
        <div>
          {/* 新規フォルダー作成 */}
          <MenuItem
            icon={<PlusIcon size={16} />}
            label="新規フォルダー作成..."
            truncateLabel
            title="新規フォルダー作成..."
            className={styles.opsItem}
            onClick={() => onOpenCreate()}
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
            className={styles.opsItem}
            onClick={() => onOpenRename()}
          />

          {/* フォルダー削除 */}
          <MenuItem
            icon={<TrashIcon size={16} />}
            label="フォルダー削除"
            truncateLabel
            danger
            disabled={deleteDisabled}
            title={deleteTitle}
            className={styles.opsItem}
            onClick={() => onDelete()}
          />
        </div>
      </Menu>
    </div>
  );
}
