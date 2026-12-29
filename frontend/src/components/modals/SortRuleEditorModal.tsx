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
} from '../../utils/sortRuleHelpers';
import { validateSortRuleDraft } from '../../utils/sortRuleDraft';
import { Modal, ModalCloseButton } from '../common/Modal';
import styles from './SortRuleEditorModal.module.css';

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
    const result = validateSortRuleDraft(draftConditions, draftTargetFolder, availableFolders);
    if (!result.ok) {
      setFormErrorMsg(result.error);
      return;
    }
    setFormErrorMsg('');
    onSubmit(result.conditions, result.targetFolder);
  };

  return (
    <Modal
      isOpen
      onClose={onCancel}
      zIndex={1100}
      ariaLabelledBy="sort-rule-edit-modal-title"
      backdropClassName={styles.backdrop}
      dialogClassName={styles.dialog}
    >
      <div className={styles.header}>
        <h3 id="sort-rule-edit-modal-title" className={styles.title}>
          {editingIndex === -1 ? '新しいルールを追加' : `ルール #${editingIndex + 1} を編集`}
        </h3>
        <ModalCloseButton onClick={onCancel} title="閉じる" className={styles.closeButton} />
      </div>

      <form onSubmit={handleCommitRuleDraft} className={styles.form}>
        {formErrorMsg && (
          <div role="alert" className={styles.error}>
            {formErrorMsg}
          </div>
        )}

        <div>
          <div className={styles.sectionLabel}>
            条件（すべて一致する場合に適用）
          </div>
          <div className={styles.conditionList}>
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
                  className={styles.condition}
                >
                  <div className={styles.conditionInputs}>
                    <select
                      value={cond.field}
                      onChange={(e) =>
                        handleChangeConditionField(idx, e.target.value as SortRuleField)
                      }
                      className={styles.fieldSelect}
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
                      className={styles.valueInput}
                    />
                    {draftConditions.length > 1 && (
                      <button
                        type="button"
                        onClick={() => handleRemoveCondition(idx)}
                        className={styles.removeButton}
                        title="条件を削除"
                      >
                        削除
                      </button>
                    )}
                  </div>
                  <label className={styles.caseOption}>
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
              className={styles.addButton}
            >
              ＋ AND条件を追加
            </button>
          )}
        </div>

        <div>
          <label htmlFor="sort-rule-target-folder" className={styles.folderLabel}>
            振り分け先フォルダー
          </label>

          <select
            id="sort-rule-target-folder"
            value={draftTargetFolder}
            onChange={(e) => setDraftTargetFolder(e.target.value)}
            className={styles.folderSelect}
          >
            <option value="">選択してください</option>
            {availableFolders.map((f) => (
              <option key={f.fullName} value={f.fullName}>
                {formatFolderDisplayName(f.fullName, f.role)}
              </option>
            ))}
          </select>
        </div>

        <div className={styles.actions}>
          <button
            type="button"
            onClick={onCancel}
            className={styles.cancelButton}
          >
            キャンセル
          </button>
          <button type="submit" className={styles.submitButton}>
            {editingIndex === -1 ? '追加する' : '更新する'}
          </button>
        </div>
      </form>
    </Modal>
  );
}
