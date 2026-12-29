import React, { useState } from 'react';
import { ComposeMode, MailDetail } from '../../types/mail';
import { downloadMailAsEml } from '../../utils/mailFormatters';
import { openMailPrintTab } from '../../utils/mailPrint';
import {
  DispatchIcon,
  DownloadIcon,
  MoreVerticalIcon,
  MoveFolderIcon,
  PrintIcon,
  TrashIcon,
} from '../common/MailIcons';
import { Menu, MenuSegmentGroup } from '../common/Menu';
import { MenuItem } from '../common/MenuItem';
import { FlagIcon } from '../common/StarIcon';
import styles from './DetailActionBar.module.css';

const FORMAT_OPTIONS = [
  { value: 'html', label: 'HTML', title: 'HTML形式で表示' },
  { value: 'text', label: 'テキスト', title: 'テキスト形式で表示' },
] as const;

export interface DetailActionMenuProps {
  detail: MailDetail;
  isCurrentFolderDraft: boolean;
  isSentOrDraft: boolean;
  currentFormat: 'html' | 'text';
  hasBothParts?: boolean;
  onChangeFormat?: (format: 'html' | 'text') => void;
  onCompose: (mode: ComposeMode, detail: MailDetail) => void;
}

export function DetailActionMenu({
  detail,
  isCurrentFolderDraft,
  isSentOrDraft,
  currentFormat,
  hasBothParts = false,
  onChangeFormat,
  onCompose,
}: DetailActionMenuProps) {
  const [isOpen, setIsOpen] = useState(false);

  return (
    <Menu
      isOpen={isOpen}
      onOpenChange={setIsOpen}
      align="end"
      hasBackdrop
      className={`action-menu-dropdown ${styles.dropdown}`}
      trigger={
        <button
          type="button"
          className="detail-more-btn"
          title="返信・転送・ダウンロード・印刷メニュー"
          aria-label="その他の操作"
        >
          <MoreVerticalIcon size={16} />
        </button>
      }
    >
      {hasBothParts && onChangeFormat && (
        <>
          <MenuSegmentGroup
            label="表示形式"
            ariaLabel="本文表示形式切替"
            value={currentFormat}
            options={FORMAT_OPTIONS}
            onChange={onChangeFormat}
            className={styles.formatSection}
          />
          <div className="action-menu-divider" />
        </>
      )}

      {isCurrentFolderDraft ? (
        <MenuItem label="編集" onClick={() => onCompose('draft', detail)} />
      ) : (
        <>
          <MenuItem label="返信" onClick={() => onCompose('reply', detail)} />
          <MenuItem label="全員に返信" onClick={() => onCompose('replyAll', detail)} />
          <MenuItem label="転送" onClick={() => onCompose('forward', detail)} />
        </>
      )}

      <div className="action-menu-divider" />

      <MenuItem
        icon={<DownloadIcon size={15} />}
        label="eml ダウンロード"
        onClick={() => downloadMailAsEml(detail.uid, detail.folder, detail.subject)}
      />
      <MenuItem
        icon={<PrintIcon size={15} />}
        label="印刷"
        onClick={() => openMailPrintTab(detail, { format: currentFormat, isSentOrDraft })}
      />
    </Menu>
  );
}

export interface DetailActionBarProps {
  selectedUid: number;
  detail: MailDetail | null;
  isSentOrDraft: boolean;
  isTrash: boolean;
  isCurrentFolderDraft: boolean;
  currentFormat: 'html' | 'text';
  hasBothParts?: boolean;
  onChangeFormat?: (format: 'html' | 'text') => void;
  onToggleFlagged?: (detail: MailDetail) => void;
  onDispatch: (uids: number[]) => void;
  onOpenMove: (uid: number) => void;
  onDelete: (uids: number[]) => void;
  onCompose: (mode: ComposeMode, detail: MailDetail) => void;
  blurOnClick?: boolean;
}

export function DetailActionBar({
  selectedUid,
  detail,
  isSentOrDraft,
  isTrash,
  isCurrentFolderDraft,
  currentFormat,
  hasBothParts = false,
  onChangeFormat,
  onToggleFlagged,
  onDispatch,
  onOpenMove,
  onDelete,
  onCompose,
  blurOnClick = false,
}: DetailActionBarProps) {
  return (
    <div className={styles.actionBar}>
      {!isSentOrDraft && !isTrash && (
        <button
          type="button"
          className="dispatch-btn"
          onClick={(e) => {
            if (blurOnClick) e.currentTarget.blur();
            onDispatch([selectedUid]);
          }}
          title="ルールに基づいて振り分け"
          aria-label="振り分け"
        >
          <DispatchIcon />
        </button>
      )}

      {!isSentOrDraft && (
        <button
          type="button"
          className="move-btn"
          onClick={(e) => {
            if (blurOnClick) e.currentTarget.blur();
            onOpenMove(selectedUid);
          }}
          title="フォルダーへ移動"
          aria-label="フォルダーへ移動"
        >
          <MoveFolderIcon />
        </button>
      )}

      <button
        type="button"
        className="delete-btn"
        onClick={(e) => {
          if (blurOnClick) e.currentTarget.blur();
          onDelete([selectedUid]);
        }}
        title={isTrash ? '完全に削除（元に戻せません）' : 'ごみ箱へ移動'}
        aria-label={isTrash ? '完全に削除' : 'ごみ箱へ移動'}
      >
        <TrashIcon />
      </button>

      {detail && onToggleFlagged && (
        <button
          type="button"
          className={`detail-flag-btn ${detail.flagged ? 'flagged' : ''}`}
          onClick={(e) => {
            if (blurOnClick) e.currentTarget.blur();
            onToggleFlagged(detail);
          }}
          title={detail.flagged ? 'フラグを外す' : 'フラグをつける'}
          aria-label={detail.flagged ? 'フラグを外す' : 'フラグをつける'}
          aria-pressed={Boolean(detail.flagged)}
        >
          <FlagIcon flagged={Boolean(detail.flagged)} size={16} />
        </button>
      )}

      {detail && (
        <DetailActionMenu
          detail={detail}
          isCurrentFolderDraft={isCurrentFolderDraft}
          isSentOrDraft={isSentOrDraft}
          currentFormat={currentFormat}
          hasBothParts={hasBothParts}
          onChangeFormat={onChangeFormat}
          onCompose={onCompose}
        />
      )}
    </div>
  );
}
