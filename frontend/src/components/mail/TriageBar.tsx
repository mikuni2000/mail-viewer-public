import React from 'react';
import type { MailAppController } from '../../hooks/useMailAppController';
import { DispatchIcon, MoveFolderIcon, TrashIcon } from '../common/MailIcons';
import { FlagIcon } from '../common/StarIcon';
import { DetailActionMenu } from './DetailActionBar';
import styles from './TriageBar.module.css';

export interface TriageBarProps {
  controller: MailAppController;
  /** 次のメールを開くのと同時に呼ぶ */
  onAdvance: () => void;
}

/**
 * スマホ版の詳細の下に置く、表示中のメールを 1 操作で処理して次へ進むためのバー。
 */
export function TriageBar({ controller, onAdvance }: TriageBarProps) {
  const { viewer, compose, canTriage } = controller;
  const { detail, triageEmail, triageDisabled } = viewer;
  if (!canTriage || !detail) return null;

  const flagged = Boolean(detail.flagged);
  const flagLabel = flagged ? 'フラグを外す' : 'フラグをつける';

  return (
    <div className={styles.bar} role="group" aria-label="表示中のメールの処理">
      <button
        type="button"
        className={styles.skip}
        disabled={triageDisabled}
        onClick={() => void triageEmail('skip', detail.uid, onAdvance)}
        title="そのままにして次へ"
      >
        スキップ
      </button>
      <button
        type="button"
        className="dispatch-btn"
        disabled={triageDisabled}
        onClick={() => void triageEmail('dispatch', detail.uid, onAdvance)}
        title="設定に基づいて振り分けて次へ"
      >
        <DispatchIcon />
        振り分け
      </button>
      <button
        type="button"
        className={`move-btn ${styles.iconButton}`}
        onClick={() => controller.openMoveModal([detail.uid])}
        title="フォルダーへ移動"
        aria-label="フォルダーへ移動"
      >
        <MoveFolderIcon />
      </button>
      <button
        type="button"
        className={`delete-btn ${styles.iconButton}`}
        disabled={triageDisabled}
        onClick={() => void triageEmail('delete', detail.uid, onAdvance)}
        title="ごみ箱へ移動"
        aria-label="ごみ箱へ移動"
      >
        <TrashIcon />
      </button>
      <button
        type="button"
        className={`detail-flag-btn ${styles.iconButton} ${flagged ? 'flagged' : ''}`}
        onClick={() => void viewer.toggleFlagged(detail.uid, detail.folder || viewer.currentFolder)}
        title={flagLabel}
        aria-label={flagLabel}
        aria-pressed={flagged}
      >
        <FlagIcon flagged={flagged} size={16} />
      </button>
      <DetailActionMenu
        detail={detail}
        isCurrentFolderDraft={compose.isCurrentFolderDraft}
        isSentOrDraft={viewer.isSentOrDraft}
        currentFormat={viewer.currentFormat}
        hasBothParts={viewer.hasBothParts}
        onChangeFormat={(fmt) => viewer.setBodyFormat(fmt)}
        onCompose={compose.openCompose}
        aiAnalysisEnabled={viewer.aiAnalysisEnabled}
        aiAnalysisLoading={viewer.aiAnalysisLoading}
        onAnalyzeWithAi={(d) => void viewer.runAiAnalysis(d)}
        triggerClassName={styles.iconButton}
        side="top"
      />
    </div>
  );
}
