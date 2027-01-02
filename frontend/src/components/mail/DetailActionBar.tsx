import React, { useEffect, useState } from 'react';
import { ComposeMode, MailDetail, parseListUnsubscribeInfo } from '../../types/mail';
import { downloadMailAsEml } from '../../utils/mailFormatters';
import { openMailPrintTab } from '../../utils/mailPrint';
import {
  AiSparklesIcon,
  DispatchIcon,
  DownloadIcon,
  MoreVerticalIcon,
  MoveFolderIcon,
  PrintIcon,
  PromoBubbleIcon,
  TrashIcon,
} from '../common/MailIcons';
import { Menu, MenuSegmentGroup } from '../common/Menu';
import { MenuItem } from '../common/MenuItem';
import { FlagIcon } from '../common/StarIcon';
import { UnsubscribeInfoModal } from '../modals/UnsubscribeInfoModal';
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
  aiAnalysisEnabled?: boolean;
  aiAnalysisLoading?: boolean;
  onAnalyzeWithAi?: (detail: MailDetail) => void;
  side?: 'top' | 'bottom';
  triggerClassName?: string;
}

export function DetailActionMenu({
  detail,
  isCurrentFolderDraft,
  isSentOrDraft,
  currentFormat,
  hasBothParts = false,
  onChangeFormat,
  onCompose,
  aiAnalysisEnabled = false,
  aiAnalysisLoading = false,
  onAnalyzeWithAi,
  side = 'bottom',
  triggerClassName,
}: DetailActionMenuProps) {
  const [isOpen, setIsOpen] = useState(false);
  const [isUnsubscribeModalOpen, setIsUnsubscribeModalOpen] = useState(false);

  useEffect(() => {
    setIsOpen(false);
    setIsUnsubscribeModalOpen(false);
  }, [detail.uid, detail.folder]);

  const unsubscribeInfo = parseListUnsubscribeInfo(detail.rawAllHeaders);
  const canOneClickUnsubscribe =
    !isSentOrDraft &&
    (Boolean(detail.hasOneClickUnsubscribe) || unsubscribeInfo.isOneClickSupported);

  return (
    <>
      <Menu
        isOpen={isOpen}
        onOpenChange={setIsOpen}
        align="end"
        side={side}
        hasBackdrop
        className={`action-menu-dropdown ${styles.dropdown}`}
        trigger={
          <button
            type="button"
            className={triggerClassName ? `detail-more-btn ${triggerClassName}` : 'detail-more-btn'}
            title="その他の操作"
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

        {!isSentOrDraft && aiAnalysisEnabled && onAnalyzeWithAi && (
          <MenuItem
            icon={<AiSparklesIcon size={15} />}
            label={aiAnalysisLoading ? 'AI 診断中...' : 'AI 診断'}
            disabled={aiAnalysisLoading}
            title="AI による安全度・配信品質診断を実行します"
            onClick={() => onAnalyzeWithAi(detail)}
          />
        )}

        {canOneClickUnsubscribe && (
          <MenuItem
            icon={<PromoBubbleIcon size={15} />}
            label="配信停止"
            title={
              unsubscribeInfo.httpsUrl
                ? `ワンクリック配信停止 (RFC 8058): ${unsubscribeInfo.httpsUrl}`
                : 'ワンクリック配信停止 (RFC 8058)'
            }
            onClick={() => setIsUnsubscribeModalOpen(true)}
          />
        )}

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

      <UnsubscribeInfoModal
        isOpen={isUnsubscribeModalOpen}
        onClose={() => setIsUnsubscribeModalOpen(false)}
        rawAllHeaders={detail.rawAllHeaders}
        unsubscribeInfo={unsubscribeInfo}
      />
    </>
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
  aiAnalysisEnabled?: boolean;
  aiAnalysisLoading?: boolean;
  onAnalyzeWithAi?: (detail: MailDetail) => void;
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
  aiAnalysisEnabled = false,
  aiAnalysisLoading = false,
  onAnalyzeWithAi,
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
          title="設定に基づいて振り分け"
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

      {!isTrash && (
        <button
          type="button"
          className="delete-btn"
          onClick={(e) => {
            if (blurOnClick) e.currentTarget.blur();
            onDelete([selectedUid]);
          }}
          title="ごみ箱へ移動"
          aria-label="ごみ箱へ移動"
        >
          <TrashIcon />
        </button>
      )}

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
          aiAnalysisEnabled={aiAnalysisEnabled}
          aiAnalysisLoading={aiAnalysisLoading}
          onAnalyzeWithAi={onAnalyzeWithAi}
        />
      )}
    </div>
  );
}
