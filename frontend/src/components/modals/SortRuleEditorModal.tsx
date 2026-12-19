'use client';

import React, { useState } from 'react';
import {
  FolderInfo,
  SortRuleCondition,
  SortRuleField,
  formatFolderDisplayName,
} from '../../types/mail';
import {
  ALL_FIELDS,
  MAX_CONDITIONS_PER_RULE,
  getFieldGroup,
  getFieldLabel,
  normalizeDomainInput,
} from '../../utils/sortRuleHelpers';

export interface SortRuleEditorModalProps {
  editingIndex: number;
  initialConditions: SortRuleCondition[];
  initialTargetFolder: string;
  availableFolders: FolderInfo[];
  onCancel: () => void;
  onSubmit: (conditions: SortRuleCondition[], targetFolder: string) => void;
}

export function SortRuleEditorModal({
  editingIndex,
  initialConditions,
  initialTargetFolder,
  availableFolders,
  onCancel,
  onSubmit,
}: SortRuleEditorModalProps) {
  const [draftConditions, setDraftConditions] = useState<SortRuleCondition[]>(initialConditions);
  const [draftTargetFolder, setDraftTargetFolder] = useState<string>(initialTargetFolder);
  const [formErrorMsg, setFormErrorMsg] = useState<string>('');

  const handleAddCondition = () => {
    const usedGroups = new Set(draftConditions.map((c) => getFieldGroup(c.field)));
    const nextField = ALL_FIELDS.find((f) => !usedGroups.has(getFieldGroup(f)));
    if (!nextField) return;
    setDraftConditions([...draftConditions, { field: nextField, value: '', caseSensitive: false }]);
  };

  const handleRemoveCondition = (idx: number) => {
    if (draftConditions.length <= 1) return;
    setDraftConditions(draftConditions.filter((_, i) => i !== idx));
  };

  const handleChangeConditionField = (idx: number, newField: SortRuleField) => {
    setDraftConditions(
      draftConditions.map((c, i) =>
        i === idx
          ? {
              ...c,
              field: newField,
              caseSensitive: newField === 'FROM_DOMAIN' ? false : c.caseSensitive,
            }
          : c
      )
    );
  };

  const handleChangeConditionValue = (idx: number, value: string) => {
    setDraftConditions(
      draftConditions.map((c, i) => (i === idx ? { ...c, value } : c))
    );
  };

  const handleToggleConditionCase = (idx: number, caseSensitive: boolean) => {
    setDraftConditions(
      draftConditions.map((c, i) => (i === idx ? { ...c, caseSensitive } : c))
    );
  };

  const handleCommitRuleDraft = (e: React.FormEvent) => {
    e.preventDefault();
    setFormErrorMsg('');

    if (draftConditions.length === 0) {
      setFormErrorMsg('少なくとも1つの条件を指定してください');
      return;
    }
    const seen = new Set<SortRuleField>();
    const seenGroups = new Set<string>();
    const normalizedDraftConditions: SortRuleCondition[] = [];
    for (const cond of draftConditions) {
      if (seen.has(cond.field)) {
        setFormErrorMsg(`同じ条件項目（${getFieldLabel(cond.field)}）は重複指定できません`);
        return;
      }
      seen.add(cond.field);
      const group = getFieldGroup(cond.field);
      if (seenGroups.has(group)) {
        setFormErrorMsg('「差出人ドメイン」と「差出人」は同時に指定できません');
        return;
      }
      seenGroups.add(group);
      const nextValue =
        cond.field === 'FROM_DOMAIN' ? normalizeDomainInput(cond.value) : cond.value;
      if (!nextValue.trim()) {
        setFormErrorMsg(`条件（${getFieldLabel(cond.field)}）の検索文字列を入力してください`);
        return;
      }
      normalizedDraftConditions.push({
        field: cond.field,
        value: nextValue,
        caseSensitive: cond.field === 'FROM_DOMAIN' ? false : cond.caseSensitive,
      });
    }

    const trimmedFolder = draftTargetFolder.trim();
    if (!trimmedFolder) {
      setFormErrorMsg('振り分け先フォルダーを選択してください');
      return;
    }
    const matchedAvailable = availableFolders.find(
      (f) => f.fullName.toLowerCase() === trimmedFolder.toLowerCase()
    );
    if (!matchedAvailable) {
      setFormErrorMsg('存在するフォルダーを選択してください');
      return;
    }

    onSubmit(normalizedDraftConditions, matchedAvailable.fullName);
  };

  return (
    <div
      style={{
        position: 'fixed',
        inset: 0,
        backgroundColor: 'rgba(0, 0, 0, 0.55)',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        zIndex: 1100,
        padding: '14px',
      }}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-labelledby="sort-rule-edit-modal-title"
        onClick={(e) => e.stopPropagation()}
        style={{
          backgroundColor: 'var(--bg-card)',
          borderRadius: '10px',
          border: '1px solid var(--border-color)',
          width: '100%',
          maxWidth: '560px',
          maxHeight: '88dvh',
          display: 'flex',
          flexDirection: 'column',
          overflow: 'hidden',
          boxShadow: '0 20px 25px -5px rgba(0, 0, 0, 0.4)',
        }}
      >
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            padding: '12px 16px',
            borderBottom: '1px solid var(--border-color)',
            flexShrink: 0,
          }}
        >
          <h3
            id="sort-rule-edit-modal-title"
            style={{ margin: 0, fontSize: '0.95rem', fontWeight: 600, color: 'var(--text-primary)' }}
          >
            {editingIndex === -1 ? '新しいルールを追加' : `ルール #${editingIndex + 1} を編集`}
          </h3>
          <button
            type="button"
            onClick={onCancel}
            style={{
              background: 'transparent',
              border: 'none',
              fontSize: '1.05rem',
              cursor: 'pointer',
              color: 'var(--text-muted)',
              padding: '4px',
              borderRadius: '4px',
              lineHeight: 1,
            }}
            title="閉じる"
            aria-label="閉じる"
          >
            ✕
          </button>
        </div>

        <form
          onSubmit={handleCommitRuleDraft}
          style={{
            padding: '14px 16px',
            overflowY: 'auto',
            display: 'flex',
            flexDirection: 'column',
            gap: '16px',
          }}
        >
          {formErrorMsg && (
            <div
              role="alert"
              style={{
                padding: '9px 12px',
                borderRadius: '6px',
                backgroundColor: 'rgba(239, 68, 68, 0.12)',
                border: '1px solid rgba(239, 68, 68, 0.4)',
                color: '#ef4444',
                fontSize: '0.84rem',
                lineHeight: 1.4,
              }}
            >
              {formErrorMsg}
            </div>
          )}

          <div>
            <div style={{ fontSize: '0.82rem', color: 'var(--text-secondary)', marginBottom: '8px' }}>
              条件（すべて一致する場合に適用）
            </div>
            <div style={{ display: 'flex', flexDirection: 'column', gap: '10px' }}>
              {draftConditions.map((cond, idx) => {
                const otherUsedGroups = new Set(
                  draftConditions
                    .filter((_, i) => i !== idx)
                    .map((c) => getFieldGroup(c.field))
                );
                const isDomainField = cond.field === 'FROM_DOMAIN';
                return (
                  <div
                    key={idx}
                    style={{
                      padding: '10px 12px',
                      borderRadius: '8px',
                      border: '1px solid var(--border-color)',
                      backgroundColor: 'var(--bg-secondary)',
                      display: 'flex',
                      flexDirection: 'column',
                      gap: '8px',
                    }}
                  >
                    <div style={{ display: 'flex', gap: '8px', alignItems: 'center', flexWrap: 'wrap' }}>
                      <select
                        value={cond.field}
                        onChange={(e) =>
                          handleChangeConditionField(idx, e.target.value as SortRuleField)
                        }
                        style={{
                          padding: '6px 8px',
                          borderRadius: '6px',
                          border: '1px solid var(--border-color)',
                          backgroundColor: 'var(--input-bg)',
                          color: 'var(--text-primary)',
                          fontSize: '0.85rem',
                        }}
                      >
                        {ALL_FIELDS.map((f) => (
                          <option
                            key={f}
                            value={f}
                            disabled={
                              f !== cond.field && otherUsedGroups.has(getFieldGroup(f))
                            }
                          >
                            {getFieldLabel(f)}
                          </option>
                        ))}
                      </select>
                      <input
                        type="text"
                        value={cond.value}
                        onChange={(e) => handleChangeConditionValue(idx, e.target.value)}
                        placeholder={
                          isDomainField
                            ? 'ドメインを入力 (例: example.com)'
                            : '含む文字列を入力...'
                        }
                        style={{
                          flex: 1,
                          minWidth: '160px',
                          padding: '6px 10px',
                          borderRadius: '6px',
                          border: '1px solid var(--border-color)',
                          backgroundColor: 'var(--input-bg)',
                          color: 'var(--text-primary)',
                          fontSize: '0.88rem',
                        }}
                      />
                      {draftConditions.length > 1 && (
                        <button
                          type="button"
                          onClick={() => handleRemoveCondition(idx)}
                          style={{
                            padding: '5px 8px',
                            borderRadius: '6px',
                            border: '1px solid var(--border-color)',
                            backgroundColor: 'transparent',
                            color: 'var(--text-muted)',
                            fontSize: '0.8rem',
                            cursor: 'pointer',
                          }}
                          title="条件を削除"
                        >
                          削除
                        </button>
                      )}
                    </div>
                    <label
                      style={{
                        display: 'inline-flex',
                        alignItems: 'center',
                        gap: '6px',
                        fontSize: '0.8rem',
                        color: 'var(--text-secondary)',
                        cursor: isDomainField ? 'not-allowed' : 'pointer',
                        opacity: isDomainField ? 0.5 : 1,
                        width: 'fit-content',
                      }}
                    >
                      <input
                        type="checkbox"
                        checked={isDomainField ? false : cond.caseSensitive}
                        disabled={isDomainField}
                        onChange={(e) => handleToggleConditionCase(idx, e.target.checked)}
                      />
                      大文字・小文字を区別する
                    </label>
                  </div>
                );
              })}
            </div>

            {draftConditions.length < MAX_CONDITIONS_PER_RULE && (
              <button
                type="button"
                onClick={handleAddCondition}
                style={{
                  marginTop: '10px',
                  padding: '6px 12px',
                  borderRadius: '6px',
                  border: '1px dashed var(--border-color)',
                  backgroundColor: 'transparent',
                  color: 'var(--accent-color, #2563eb)',
                  fontSize: '0.84rem',
                  cursor: 'pointer',
                }}
              >
                ＋ AND条件を追加
              </button>
            )}
          </div>

          <div>
            <label
              htmlFor="sort-rule-target-folder"
              style={{ display: 'block', fontSize: '0.82rem', color: 'var(--text-secondary)', marginBottom: '6px' }}
            >
              振り分け先フォルダー
            </label>

            <select
              id="sort-rule-target-folder"
              value={draftTargetFolder}
              onChange={(e) => setDraftTargetFolder(e.target.value)}
              style={{
                width: '100%',
                padding: '8px 10px',
                borderRadius: '6px',
                border: '1px solid var(--border-color)',
                backgroundColor: 'var(--input-bg)',
                color: 'var(--text-primary)',
                fontSize: '0.88rem',
                boxSizing: 'border-box',
              }}
            >
              <option value="">選択してください</option>
              {availableFolders.map((f) => (
                <option key={f.fullName} value={f.fullName}>
                  {formatFolderDisplayName(f.fullName, f.role)}
                </option>
              ))}
            </select>
          </div>

          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '8px', marginTop: '4px' }}>
            <button
              type="button"
              onClick={onCancel}
              style={{
                padding: '8px 14px',
                borderRadius: '6px',
                border: '1px solid var(--border-color)',
                backgroundColor: 'transparent',
                color: 'var(--text-primary)',
                fontSize: '0.85rem',
                cursor: 'pointer',
              }}
            >
              キャンセル
            </button>
            <button
              type="submit"
              style={{
                padding: '8px 16px',
                borderRadius: '6px',
                border: 'none',
                backgroundColor: 'var(--accent-color, #2563eb)',
                color: '#ffffff',
                fontSize: '0.85rem',
                fontWeight: 500,
                cursor: 'pointer',
              }}
            >
              {editingIndex === -1 ? '追加する' : '更新する'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
