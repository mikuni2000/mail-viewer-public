import React from 'react';
import { FolderInfo, FolderRole, SortRule } from '../../types/mail';
import { FolderIcon } from '../common/FolderIcon';
import { useSortRuleTest } from '../../hooks/useSortRuleTest';
import { SortRuleDragState } from '../../hooks/useSortRuleDrag';
import { getFieldLabel, resolveFolderLabel } from '../../utils/sortRuleHelpers';
import styles from './SortRuleListTab.module.css';

function testResultToggleClass(count: number, sampleCount: number): string {
  return [
    styles.testResultToggle,
    count > 0 ? styles.hasHits : '',
    sampleCount > 0 ? styles.expandable : '',
  ]
    .filter(Boolean)
    .join(' ');
}

export interface SortRuleListTabProps {
  active: boolean;
  rules: SortRule[];
  folders: FolderInfo[];
  archiveFolder?: FolderInfo;
  archiveFolderName: string;
  testState: ReturnType<typeof useSortRuleTest>;
  expandedSampleKey: string | null;
  setExpandedSampleKey: (key: string | null) => void;
  rulesScrollRef: React.RefObject<HTMLDivElement | null>;
  ruleCardRefs: React.RefObject<Map<number, HTMLDivElement>>;
  dragState: SortRuleDragState | null;
  onStartRuleDrag: (e: React.PointerEvent<HTMLButtonElement>, fromIndex: number) => void;
  onToggleRuleEnabled: (index: number) => void;
  onMoveRule: (index: number, delta: -1 | 1) => void;
  onEditRule: (index: number) => void;
  onDeleteRule: (index: number) => void;
}

export function SortRuleListTab({
  active,
  rules,
  folders,
  archiveFolder,
  archiveFolderName,
  testState,
  expandedSampleKey,
  setExpandedSampleKey,
  rulesScrollRef,
  ruleCardRefs,
  dragState,
  onStartRuleDrag,
  onToggleRuleEnabled,
  onMoveRule,
  onEditRule,
  onDeleteRule,
}: SortRuleListTabProps) {
  const denom = testState.processedCount > 0 ? testState.processedCount : 1;

  return (
    <div
      ref={rulesScrollRef}
      hidden={!active}
      className={styles.tabPanel}
    >
      <div className={styles.content}>
        <span className={styles.hint}>
          上から順に評価され、最初に一致したルールが適用されます。
        </span>

        {rules.length === 0 ? (
          <div className={styles.empty}>
            振り分けルールは登録されていません。「＋ ルール追加」または「差出人候補」タブから追加できます。
          </div>
        ) : (
          <div className={styles.ruleList}>
            {rules.map((rule, idx) => {
              const folderInfo = resolveFolderLabel(folders, rule.targetFolder);
              const hasTargetFolder = Boolean(rule.targetFolder.trim());
              const ruleKey = rule.id || `index:${idx}`;
              const hitCount = testState.ruleHitCounts[ruleKey] || 0;
              const hitRatio = testState.processedCount > 0 ? (hitCount / denom) * 100 : 0;
              const samples = testState.ruleSamples[ruleKey] || [];
              const isExpanded = expandedSampleKey === ruleKey;
              const isEnabled = rule.enabled !== false;
              const isDraggingThis = dragState?.fromIndex === idx;
              const showInsertBefore =
                dragState !== null &&
                dragState.dropIndex === idx &&
                dragState.dropIndex !== dragState.fromIndex &&
                dragState.dropIndex !== dragState.fromIndex + 1;

              return (
                <React.Fragment key={ruleKey}>
                  {showInsertBefore && (
                    <div className={styles.dropIndicator} />
                  )}
                  <div
                    ref={(el) => {
                      if (el) {
                        ruleCardRefs.current.set(idx, el);
                      } else {
                        ruleCardRefs.current.delete(idx);
                      }
                    }}
                    className={isDraggingThis ? `${styles.ruleCard} ${styles.dragging}` : styles.ruleCard}
                  >
                    <button
                      type="button"
                      disabled={rules.length <= 1}
                      onPointerDown={(e) => onStartRuleDrag(e, idx)}
                      title="ドラッグして順番を変更"
                      aria-label={`ルール #${idx + 1} をドラッグして順番を変更`}
                      className={styles.dragHandle}
                    >
                      <svg width="12" height="16" viewBox="0 0 12 16" fill="currentColor" aria-hidden="true">
                        <circle cx="3.5" cy="3" r="1.3" />
                        <circle cx="8.5" cy="3" r="1.3" />
                        <circle cx="3.5" cy="8" r="1.3" />
                        <circle cx="8.5" cy="8" r="1.3" />
                        <circle cx="3.5" cy="13" r="1.3" />
                        <circle cx="8.5" cy="13" r="1.3" />
                      </svg>
                    </button>

                    <div className={styles.ruleBody}>
                      <div className={styles.ruleHeader}>
                        <div className={styles.ruleSummary}>
                          <span className={styles.ruleNumber}>
                            #{idx + 1}
                          </span>
                          <button
                            type="button"
                            role="switch"
                            aria-checked={isEnabled}
                            disabled={!hasTargetFolder}
                            aria-label={`ルール #${idx + 1} を${isEnabled ? '無効' : '有効'}にする`}
                            title={
                              !hasTargetFolder
                                ? '振り分け先フォルダーを選択すると有効にできます'
                                : isEnabled
                                ? '有効（クリックで無効化）'
                                : '無効（クリックで有効化）'
                            }
                            onClick={() => onToggleRuleEnabled(idx)}
                            className={styles.enabledSwitch}
                          >
                            <span className={styles.switchThumb} />
                          </button>
                          <span
                            title={hasTargetFolder ? folderInfo.label : '振り分け先フォルダー未選択'}
                            className={[
                              styles.targetFolder,
                              hasTargetFolder ? '' : styles.unselected,
                              isEnabled ? '' : styles.ruleDisabled,
                            ]
                              .filter(Boolean)
                              .join(' ')}
                          >
                            {hasTargetFolder && (
                              <span className={styles.folderIcon}>
                                <FolderIcon folderName={rule.targetFolder} role={folderInfo.role} size={15} />
                              </span>
                            )}
                            <span className={styles.folderName}>
                              {hasTargetFolder ? folderInfo.label : '（未選択）'}
                            </span>
                          </span>
                        </div>

                        <div className={styles.ruleActions}>
                          <button
                            type="button"
                            disabled={idx === 0}
                            onClick={() => onMoveRule(idx, -1)}
                            title="上へ移動"
                            aria-label="上へ移動"
                            className={styles.iconButton}
                          >
                            ↑
                          </button>
                          <button
                            type="button"
                            disabled={idx === rules.length - 1}
                            onClick={() => onMoveRule(idx, 1)}
                            title="下へ移動"
                            aria-label="下へ移動"
                            className={styles.iconButton}
                          >
                            ↓
                          </button>
                          <button
                            type="button"
                            onClick={() => onEditRule(idx)}
                            className={styles.editButton}
                          >
                            編集
                          </button>
                          <button
                            type="button"
                            onClick={() => onDeleteRule(idx)}
                            title="削除"
                            aria-label="削除"
                            className={styles.deleteButton}
                          >
                            ✕
                          </button>
                        </div>
                      </div>

                      <div
                        className={
                          isEnabled ? styles.conditions : `${styles.conditions} ${styles.ruleDisabled}`
                        }
                      >
                        {rule.conditions.map((c, cIdx) => (
                          <span key={cIdx} className={styles.condition}>
                            {cIdx > 0 && (
                              <strong className={styles.conditionAnd}>
                                AND
                              </strong>
                            )}
                            <span className={styles.conditionField}>
                              {getFieldLabel(c.field)}
                            </span>
                            <span className={styles.conditionValue}>
                              {c.value}
                            </span>
                            {c.caseSensitive && c.field !== 'FROM_DOMAIN' && (
                              <span className={styles.conditionNote}>
                                (大小区別)
                              </span>
                            )}
                          </span>
                        ))}
                      </div>

                      {testState.hasTestResult && (
                        <div className={styles.testResult}>
                          <button
                            type="button"
                            onClick={() => {
                              if (samples.length > 0) {
                                setExpandedSampleKey(isExpanded ? null : ruleKey);
                              }
                            }}
                            className={testResultToggleClass(hitCount, samples.length)}
                          >
                            <span>
                              {hitCount > 0 ? '✅ ' : '⚪ '}テスト一致
                            </span>
                            <span className={styles.hitCount}>
                              {hitCount.toLocaleString()}件 ({hitRatio.toFixed(1)}%)
                              {samples.length > 0 ? (isExpanded ? ' ▲' : ' ▼') : ''}
                            </span>
                          </button>
                          {hitCount > 0 && (
                            <div className={styles.ratioTrack}>
                              <div
                                className={styles.ratioBar}
                                style={{ width: `${Math.max(2, Math.min(100, hitRatio))}%` }}
                              />
                            </div>
                          )}
                          {isExpanded && samples.length > 0 && (
                            <div className={styles.samples}>
                              {samples.map((s) => (
                                <div key={s.uid} className={styles.sample}>
                                  ・{s.subject} <span className={styles.sampleFrom}>({s.from})</span>
                                </div>
                              ))}
                            </div>
                          )}
                        </div>
                      )}
                    </div>
                  </div>
                </React.Fragment>
              );
            })}
            {dragState !== null &&
              dragState.dropIndex === rules.length &&
              dragState.dropIndex !== dragState.fromIndex + 1 && (
                <div className={styles.dropIndicator} />
              )}
          </div>
        )}

        {/* 不一致（アーカイブ移動対象） */}
        <div className={styles.unmatchedCard}>
          <div className={styles.unmatchedHeader}>
            <span className={styles.unmatchedLabel}>
              上記以外
            </span>
            <span className={styles.archiveFolder}>
              <span className={styles.folderIcon}>
                <FolderIcon
                  folderName={archiveFolder?.fullName || 'Archive'}
                  role={archiveFolder?.role || 'ARCHIVE'}
                  size={15}
                />
              </span>
              <span>{archiveFolderName}</span>
            </span>
          </div>

          {testState.hasTestResult && (() => {
            const unmatchedRatio =
              testState.processedCount > 0 ? (testState.unmatchedCount / denom) * 100 : 0;
            const isUnmatchedExpanded = expandedSampleKey === '__unmatched__';
            return (
              <div className={styles.testResult}>
                <button
                  type="button"
                  onClick={() => {
                    if (testState.unmatchedSamples.length > 0) {
                      setExpandedSampleKey(isUnmatchedExpanded ? null : '__unmatched__');
                    }
                  }}
                  className={testResultToggleClass(
                    testState.unmatchedCount,
                    testState.unmatchedSamples.length
                  )}
                >
                  <span>
                    テスト不一致
                  </span>
                  <span className={styles.hitCount}>
                    {testState.unmatchedCount.toLocaleString()}件 ({unmatchedRatio.toFixed(1)}%)
                    {testState.unmatchedSamples.length > 0
                      ? isUnmatchedExpanded
                        ? ' ▲'
                        : ' ▼'
                      : ''}
                  </span>
                </button>
                {testState.unmatchedCount > 0 && (
                  <div className={styles.ratioTrack}>
                    <div
                      className={styles.ratioBar}
                      style={{ width: `${Math.max(2, Math.min(100, unmatchedRatio))}%` }}
                    />
                  </div>
                )}
                {isUnmatchedExpanded && testState.unmatchedSamples.length > 0 && (
                  <div className={styles.samples}>
                    {testState.unmatchedSamples.map((s) => (
                      <div key={s.uid} className={styles.sample}>
                        ・{s.subject} <span className={styles.sampleFrom}>({s.from})</span>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            );
          })()}
        </div>
      </div>
    </div>
  );
}

export interface SortRuleDragOverlayProps {
  fromIndex: number;
  clientX: number;
  clientY: number;
  targetFolder: string;
  folderLabel: { label: string; role?: FolderRole; exists: boolean };
}

export function SortRuleDragOverlay({
  fromIndex,
  clientX,
  clientY,
  targetFolder,
  folderLabel,
}: SortRuleDragOverlayProps) {
  const hasDragFolder = Boolean(targetFolder.trim());
  return (
    <div
      className={styles.dragOverlay}
      style={{ left: clientX + 14, top: clientY - 18 }}
    >
      <span className={styles.overlayNumber}>#{fromIndex + 1}</span>
      {hasDragFolder && <FolderIcon folderName={targetFolder} role={folderLabel.role} size={14} />}
      <span className={styles.folderName}>
        {hasDragFolder ? folderLabel.label : '（未選択）'}
      </span>
    </div>
  );
}
