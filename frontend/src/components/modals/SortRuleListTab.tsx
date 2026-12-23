'use client';

import React from 'react';
import { FolderInfo, FolderRole, SortRule } from '../../types/mail';
import { FolderIcon } from '../common/FolderIcon';
import { useSortRuleTest } from '../../hooks/useSortRuleTest';
import { SortRuleDragState } from '../../hooks/useSortRuleDrag';
import { getFieldLabel, resolveFolderLabel } from '../../utils/sortRuleHelpers';

export interface SortRuleListTabProps {
  active: boolean;
  rules: SortRule[];
  folders: FolderInfo[];
  archiveFolder?: FolderInfo;
  archiveFolderName: string;
  testState: ReturnType<typeof useSortRuleTest>;
  expandedSampleKey: string | null;
  setExpandedSampleKey: (key: string | null) => void;
  rulesScrollRef: React.RefObject<HTMLDivElement>;
  ruleCardRefs: React.MutableRefObject<Map<number, HTMLDivElement>>;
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
      style={{
        padding: '12px 14px',
        overflowY: 'auto',
        flex: 1,
        display: active ? 'block' : 'none',
      }}
    >
      <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
        <span style={{ fontSize: '0.78rem', color: 'var(--text-muted)' }}>
          上から順に評価され、最初に一致したルールが適用されます。
        </span>

        {rules.length === 0 ? (
          <div
            style={{
              padding: '28px 16px',
              textAlign: 'center',
              borderRadius: '8px',
              border: '1px dashed var(--border-color)',
              color: 'var(--text-muted)',
              fontSize: '0.86rem',
            }}
          >
            振り分けルールは登録されていません。「＋ ルール追加」または「差出人候補」タブから追加できます。
          </div>
        ) : (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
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
                    <div
                      style={{
                        height: '3px',
                        borderRadius: '999px',
                        backgroundColor: 'var(--accent-color, #2563eb)',
                        margin: '1px 0',
                      }}
                    />
                  )}
                  <div
                    ref={(el) => {
                      if (el) {
                        ruleCardRefs.current.set(idx, el);
                      } else {
                        ruleCardRefs.current.delete(idx);
                      }
                    }}
                    style={{
                      padding: '10px 10px',
                      borderRadius: '8px',
                      border: isDraggingThis
                        ? '1px dashed var(--accent-color, #2563eb)'
                        : '1px solid var(--border-color)',
                      backgroundColor: 'var(--bg-secondary)',
                      opacity: isDraggingThis ? 0.45 : 1,
                      display: 'flex',
                      alignItems: 'stretch',
                      gap: '8px',
                      transition: 'opacity 0.12s ease',
                    }}
                  >
                    <button
                      type="button"
                      disabled={rules.length <= 1}
                      onPointerDown={(e) => onStartRuleDrag(e, idx)}
                      title="ドラッグして順番を変更"
                      aria-label={`ルール #${idx + 1} をドラッグして順番を変更`}
                      style={{
                        width: '26px',
                        padding: 0,
                        border: '1px solid var(--border-color)',
                        borderRadius: '6px',
                        backgroundColor: 'var(--bg-body)',
                        color: rules.length <= 1 ? 'var(--border-color)' : 'var(--text-muted)',
                        cursor:
                          rules.length <= 1
                            ? 'default'
                            : isDraggingThis
                            ? 'grabbing'
                            : 'grab',
                        touchAction: 'none',
                        userSelect: 'none',
                        alignSelf: 'stretch',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        flexShrink: 0,
                      }}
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

                    <div
                      style={{
                        flex: '1 1 0',
                        minWidth: 0,
                        display: 'flex',
                        flexDirection: 'column',
                        gap: '8px',
                      }}
                    >
                      <div
                        style={{
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'space-between',
                          gap: '6px',
                          flexWrap: 'nowrap',
                        }}
                      >
                        <div
                          style={{
                            display: 'flex',
                            alignItems: 'center',
                            gap: '5px',
                            flexWrap: 'nowrap',
                            minWidth: 0,
                            flex: '1 1 0',
                          }}
                        >
                          <span
                            style={{
                              fontSize: '0.75rem',
                              fontWeight: 700,
                              color: 'var(--text-primary)',
                              flexShrink: 0,
                            }}
                          >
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
                            style={{
                              width: '30px',
                              height: '17px',
                              padding: '2px',
                              borderRadius: '999px',
                              border: 'none',
                              backgroundColor: isEnabled
                                ? 'var(--accent-color, #2563eb)'
                                : 'var(--border-color)',
                              display: 'inline-flex',
                              alignItems: 'center',
                              justifyContent: isEnabled ? 'flex-end' : 'flex-start',
                              cursor: !hasTargetFolder ? 'not-allowed' : 'pointer',
                              opacity: !hasTargetFolder ? 0.45 : 1,
                              flexShrink: 0,
                              transition: 'background-color 0.15s ease',
                            }}
                          >
                            <span
                              style={{
                                width: '13px',
                                height: '13px',
                                borderRadius: '50%',
                                backgroundColor: '#ffffff',
                                boxShadow: '0 1px 2px rgba(0, 0, 0, 0.25)',
                              }}
                            />
                          </button>
                          <span
                            title={hasTargetFolder ? folderInfo.label : '振り分け先フォルダー未選択'}
                            style={{
                              display: 'inline-flex',
                              alignItems: 'center',
                              gap: '4px',
                              fontSize: '0.82rem',
                              fontWeight: hasTargetFolder ? 600 : 400,
                              color: hasTargetFolder ? 'var(--text-primary)' : 'var(--text-muted)',
                              minWidth: 0,
                              opacity: isEnabled ? 1 : 0.55,
                            }}
                          >
                            {hasTargetFolder && (
                              <span style={{ display: 'inline-flex', alignItems: 'center', flexShrink: 0, color: 'var(--text-secondary)' }}>
                                <FolderIcon folderName={rule.targetFolder} role={folderInfo.role} size={15} />
                              </span>
                            )}
                            <span
                              style={{
                                overflow: 'hidden',
                                textOverflow: 'ellipsis',
                                whiteSpace: 'nowrap',
                              }}
                            >
                              {hasTargetFolder ? folderInfo.label : '（未選択）'}
                            </span>
                          </span>
                        </div>

                        <div style={{ display: 'flex', alignItems: 'center', gap: '4px', flexShrink: 0 }}>
                          <button
                            type="button"
                            disabled={idx === 0}
                            onClick={() => onMoveRule(idx, -1)}
                            title="上へ移動"
                            aria-label="上へ移動"
                            style={{
                              width: '22px',
                              height: '22px',
                              padding: 0,
                              borderRadius: '4px',
                              border: '1px solid var(--border-color)',
                              backgroundColor: 'transparent',
                              color: idx === 0 ? 'var(--text-muted)' : 'var(--text-primary)',
                              cursor: idx === 0 ? 'not-allowed' : 'pointer',
                              fontSize: '0.74rem',
                              lineHeight: 1,
                              display: 'inline-flex',
                              alignItems: 'center',
                              justifyContent: 'center',
                            }}
                          >
                            ↑
                          </button>
                          <button
                            type="button"
                            disabled={idx === rules.length - 1}
                            onClick={() => onMoveRule(idx, 1)}
                            title="下へ移動"
                            aria-label="下へ移動"
                            style={{
                              width: '22px',
                              height: '22px',
                              padding: 0,
                              borderRadius: '4px',
                              border: '1px solid var(--border-color)',
                              backgroundColor: 'transparent',
                              color: idx === rules.length - 1 ? 'var(--text-muted)' : 'var(--text-primary)',
                              cursor: idx === rules.length - 1 ? 'not-allowed' : 'pointer',
                              fontSize: '0.74rem',
                              lineHeight: 1,
                              display: 'inline-flex',
                              alignItems: 'center',
                              justifyContent: 'center',
                            }}
                          >
                            ↓
                          </button>
                          <button
                            type="button"
                            onClick={() => onEditRule(idx)}
                            style={{
                              padding: '3px 8px',
                              borderRadius: '4px',
                              border: '1px solid var(--border-color)',
                              backgroundColor: 'transparent',
                              color: 'var(--text-primary)',
                              cursor: 'pointer',
                              fontSize: '0.74rem',
                              whiteSpace: 'nowrap',
                            }}
                          >
                            編集
                          </button>
                          <button
                            type="button"
                            onClick={() => onDeleteRule(idx)}
                            title="削除"
                            aria-label="削除"
                            style={{
                              width: '22px',
                              height: '22px',
                              padding: 0,
                              borderRadius: '4px',
                              border: '1px solid var(--border-color)',
                              backgroundColor: 'transparent',
                              color: '#ef4444',
                              cursor: 'pointer',
                              fontSize: '0.74rem',
                              lineHeight: 1,
                              display: 'inline-flex',
                              alignItems: 'center',
                              justifyContent: 'center',
                            }}
                          >
                            ✕
                          </button>
                        </div>
                      </div>

                      <div
                        style={{
                          display: 'flex',
                          flexWrap: 'wrap',
                          gap: '6px',
                          fontSize: '0.8rem',
                          color: 'var(--text-secondary)',
                          opacity: isEnabled ? 1 : 0.55,
                        }}
                      >
                        {rule.conditions.map((c, cIdx) => (
                          <span
                            key={cIdx}
                            style={{
                              display: 'inline-flex',
                              alignItems: 'center',
                              flexWrap: 'wrap',
                              gap: '5px',
                              backgroundColor: 'var(--bg-subtle)',
                              border: '1px solid var(--border-color)',
                              borderRadius: '6px',
                              padding: '4px 8px',
                              maxWidth: '100%',
                              lineHeight: 1.35,
                            }}
                          >
                            {cIdx > 0 && (
                              <strong style={{ fontSize: '0.7rem', color: 'var(--accent-text, var(--text-muted))' }}>
                                AND
                              </strong>
                            )}
                            <span style={{ fontSize: '0.72rem', fontWeight: 600, color: 'var(--text-muted)' }}>
                              {getFieldLabel(c.field)}
                            </span>
                            <span
                              style={{
                                fontSize: '0.8rem',
                                fontWeight: 500,
                                color: 'var(--text-primary)',
                                backgroundColor: 'var(--bg-card)',
                                borderRadius: '4px',
                                padding: '1px 6px',
                                wordBreak: 'break-word',
                                whiteSpace: 'normal',
                              }}
                            >
                              {c.value}
                            </span>
                            {c.caseSensitive && c.field !== 'FROM_DOMAIN' && (
                              <span style={{ fontSize: '0.7rem', color: 'var(--text-muted)' }}>
                                (大小区別)
                              </span>
                            )}
                          </span>
                        ))}
                      </div>

                      {testState.hasTestResult && (
                        <div
                          style={{
                            display: 'flex',
                            flexDirection: 'column',
                            gap: '5px',
                            padding: '6px 8px',
                            borderRadius: '6px',
                            backgroundColor: 'var(--bg-body)',
                            border: '1px solid var(--border-color)',
                          }}
                        >
                          <button
                            type="button"
                            onClick={() => {
                              if (samples.length > 0) {
                                setExpandedSampleKey(isExpanded ? null : ruleKey);
                              }
                            }}
                            style={{
                              display: 'flex',
                              alignItems: 'center',
                              justifyContent: 'space-between',
                              gap: '8px',
                              background: 'none',
                              border: 'none',
                              padding: 0,
                              textAlign: 'left',
                              width: '100%',
                              cursor: samples.length > 0 ? 'pointer' : 'default',
                              color: 'inherit',
                              fontSize: '0.78rem',
                            }}
                          >
                            <span
                              style={{
                                fontWeight: hitCount > 0 ? 700 : 400,
                                color: 'var(--accent-text)',
                              }}
                            >
                              {hitCount > 0 ? '✅ ' : '⚪ '}テスト一致
                            </span>
                            <span
                              style={{
                                fontWeight: hitCount > 0 ? 700 : 400,
                                color: 'var(--accent-text)',
                                fontVariantNumeric: 'tabular-nums',
                              }}
                            >
                              {hitCount.toLocaleString()}件 ({hitRatio.toFixed(1)}%)
                              {samples.length > 0 ? (isExpanded ? ' ▲' : ' ▼') : ''}
                            </span>
                          </button>
                          {hitCount > 0 && (
                            <div
                              style={{
                                width: '100%',
                                height: '4px',
                                borderRadius: '999px',
                                backgroundColor: 'var(--border-color)',
                                overflow: 'hidden',
                              }}
                            >
                              <div
                                style={{
                                  width: `${Math.max(2, Math.min(100, hitRatio))}%`,
                                  height: '100%',
                                  backgroundColor: 'var(--accent-color, #2563eb)',
                                }}
                              />
                            </div>
                          )}
                          {isExpanded && samples.length > 0 && (
                            <div
                              style={{
                                marginTop: '2px',
                                paddingTop: '6px',
                                borderTop: '1px dashed var(--border-color)',
                                display: 'flex',
                                flexDirection: 'column',
                                gap: '4px',
                                fontSize: '0.75rem',
                                color: 'var(--text-secondary)',
                              }}
                            >
                              {samples.map((s) => (
                                <div key={s.uid} style={{ wordBreak: 'break-all' }}>
                                  ・{s.subject} <span style={{ color: 'var(--text-muted)' }}>({s.from})</span>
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
                <div
                  style={{
                    height: '3px',
                    borderRadius: '999px',
                    backgroundColor: 'var(--accent-color, #2563eb)',
                    margin: '1px 0',
                  }}
                />
              )}
          </div>
        )}

        {/* 不一致（アーカイブ移動対象） */}
        <div
          style={{
            padding: '10px 12px',
            borderRadius: '8px',
            border: '1px dashed var(--border-color)',
            backgroundColor: 'var(--bg-secondary)',
            display: 'flex',
            flexDirection: 'column',
            gap: '8px',
          }}
        >
          <div
            style={{
              display: 'flex',
              alignItems: 'center',
              gap: '6px',
              flexWrap: 'wrap',
            }}
          >
            <span
              style={{
                fontSize: '0.75rem',
                fontWeight: 700,
                color: '#ef4444',
              }}
            >
              上記以外
            </span>
            <span
              style={{
                display: 'inline-flex',
                alignItems: 'center',
                gap: '5px',
                fontSize: '0.84rem',
                fontWeight: 600,
                color: 'var(--text-primary)',
                wordBreak: 'break-word',
              }}
            >
              <span style={{ display: 'inline-flex', alignItems: 'center', flexShrink: 0, color: 'var(--text-secondary)' }}>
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
              <div
                style={{
                  display: 'flex',
                  flexDirection: 'column',
                  gap: '5px',
                  padding: '6px 8px',
                  borderRadius: '6px',
                  backgroundColor: 'var(--bg-body)',
                  border: '1px solid var(--border-color)',
                }}
              >
                <button
                  type="button"
                  onClick={() => {
                    if (testState.unmatchedSamples.length > 0) {
                      setExpandedSampleKey(isUnmatchedExpanded ? null : '__unmatched__');
                    }
                  }}
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    gap: '8px',
                    background: 'none',
                    border: 'none',
                    padding: 0,
                    textAlign: 'left',
                    width: '100%',
                    cursor: testState.unmatchedSamples.length > 0 ? 'pointer' : 'default',
                    color: 'inherit',
                    fontSize: '0.78rem',
                  }}
                >
                  <span
                    style={{
                      fontWeight: testState.unmatchedCount > 0 ? 700 : 400,
                      color: 'var(--accent-text)',
                    }}
                  >
                    テスト不一致
                  </span>
                  <span
                    style={{
                      fontWeight: testState.unmatchedCount > 0 ? 700 : 400,
                      color: 'var(--accent-text)',
                      fontVariantNumeric: 'tabular-nums',
                    }}
                  >
                    {testState.unmatchedCount.toLocaleString()}件 ({unmatchedRatio.toFixed(1)}%)
                    {testState.unmatchedSamples.length > 0
                      ? isUnmatchedExpanded
                        ? ' ▲'
                        : ' ▼'
                      : ''}
                  </span>
                </button>
                {testState.unmatchedCount > 0 && (
                  <div
                    style={{
                      width: '100%',
                      height: '4px',
                      borderRadius: '999px',
                      backgroundColor: 'var(--border-color)',
                      overflow: 'hidden',
                    }}
                  >
                    <div
                      style={{
                        width: `${Math.max(2, Math.min(100, unmatchedRatio))}%`,
                        height: '100%',
                        backgroundColor: 'var(--accent-color, #2563eb)',
                      }}
                    />
                  </div>
                )}
                {isUnmatchedExpanded && testState.unmatchedSamples.length > 0 && (
                  <div
                    style={{
                      marginTop: '2px',
                      paddingTop: '6px',
                      borderTop: '1px dashed var(--border-color)',
                      display: 'flex',
                      flexDirection: 'column',
                      gap: '4px',
                      fontSize: '0.75rem',
                      color: 'var(--text-secondary)',
                    }}
                  >
                    {testState.unmatchedSamples.map((s) => (
                      <div key={s.uid} style={{ wordBreak: 'break-all' }}>
                        ・{s.subject} <span style={{ color: 'var(--text-muted)' }}>({s.from})</span>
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
      style={{
        position: 'fixed',
        left: clientX + 14,
        top: clientY - 18,
        zIndex: 1200,
        pointerEvents: 'none',
        padding: '6px 10px',
        borderRadius: '8px',
        border: '1px solid var(--accent-color, #2563eb)',
        backgroundColor: 'var(--bg-card)',
        boxShadow: '0 10px 25px rgba(0, 0, 0, 0.35)',
        display: 'inline-flex',
        alignItems: 'center',
        gap: '6px',
        fontSize: '0.82rem',
        fontWeight: 600,
        color: 'var(--text-primary)',
        maxWidth: '260px',
        whiteSpace: 'nowrap',
        overflow: 'hidden',
      }}
    >
      <span style={{ fontSize: '0.75rem', fontWeight: 700 }}>#{fromIndex + 1}</span>
      {hasDragFolder && <FolderIcon folderName={targetFolder} role={folderLabel.role} size={14} />}
      <span style={{ overflow: 'hidden', textOverflow: 'ellipsis' }}>
        {hasDragFolder ? folderLabel.label : '（未選択）'}
      </span>
    </div>
  );
}
