import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Modal, ModalCloseButton } from '../common/Modal';
import {
  FolderInfo,
  SortRule,
  SortRuleCondition,
  SortRuleField,
  formatFolderDisplayName,
  isArchiveFolder,
  isSentOrDraftsFolder,
  isTrashFolder,
} from '../../types/mail';
import {
  exportSortRulesXml,
  importSortRulesXml,
  saveSortRules,
} from '../../api/mailService';
import { queryKeys, sortRulesQuery } from '../../api/queries';
import { useSortRuleTest } from '../../hooks/useSortRuleTest';
import { useSortRuleDrag } from '../../hooks/useSortRuleDrag';
import { ConfirmModal } from './ConfirmModal';
import { SortRuleCandidatesTab } from './SortRuleCandidatesTab';
import { SortRuleEditorModal } from './SortRuleEditorModal';
import { SortRuleToolbar } from './SortRuleToolbar';
import { SortRuleDragOverlay, SortRuleListTab } from './SortRuleListTab';
import {
  createClientRuleId,
  resolveFolderLabel,
  sanitizeRulesForFolders,
} from '../../utils/sortRuleHelpers';
import styles from './SortRuleModal.module.css';

export interface SortRuleModalProps {
  isOpen: boolean;
  folders: FolderInfo[];
  onClose: () => void;
  onShowToast?: (message: string) => void;
  onSaveAndDispatch?: () => void;
  currentFolder?: string;
  currentFolderDisplayName?: string;
}

export function SortRuleModal({
  isOpen,
  folders,
  onClose,
  onShowToast,
  onSaveAndDispatch,
  currentFolder,
  currentFolderDisplayName,
}: SortRuleModalProps) {
  const availableFolders = folders.filter(
    (f) => !isTrashFolder(f.fullName, f.role) && !isSentOrDraftsFolder(f.fullName, f.role)
  );
  const availableFoldersRef = useRef<FolderInfo[]>(availableFolders);
  availableFoldersRef.current = availableFolders;
  const hasFoldersLoadedRef = useRef<boolean>(folders.length > 0);
  hasFoldersLoadedRef.current = folders.length > 0;

  const archiveFolder = folders.find((f) => isArchiveFolder(f.fullName, f.role));
  const archiveFolderName = archiveFolder
    ? formatFolderDisplayName(archiveFolder.fullName, archiveFolder.role)
    : 'アーカイブ';
  const currentFolderInfo = currentFolder
    ? folders.find((f) => f.fullName === currentFolder)
    : undefined;
  const canDispatchCurrentFolder = Boolean(
    currentFolder &&
      !isArchiveFolder(currentFolder, currentFolderInfo?.role) &&
      !isTrashFolder(currentFolder, currentFolderInfo?.role) &&
      !isSentOrDraftsFolder(currentFolder, currentFolderInfo?.role)
  );

  const queryClient = useQueryClient();
  const [rules, setRules] = useState<SortRule[]>([]);
  const [maxRules, setMaxRules] = useState<number>(50);
  const [loading, setLoading] = useState<boolean>(false);
  const [savingMode, setSavingMode] = useState<'save' | 'dispatch' | null>(null);
  const [exporting, setExporting] = useState<boolean>(false);
  const [errorMsg, setErrorMsg] = useState<string>('');
  const [addedCandidateDomains, setAddedCandidateDomains] = useState<Record<string, string>>({});
  const [addingCandidateDomain, setAddingCandidateDomain] = useState<string | null>(null);
  const [showDiscardConfirm, setShowDiscardConfirm] = useState<boolean>(false);
  const [dirty, setDirty] = useState<boolean>(false);
  const [activeTab, setActiveTab] = useState<'rules' | 'domains'>('rules');
  const [expandedSampleKey, setExpandedSampleKey] = useState<string | null>(null);
  const [pendingImportFile, setPendingImportFile] = useState<File | null>(null);
  const [editingState, setEditingState] = useState<{
    index: number;
    initialConditions: SortRuleCondition[];
    initialTargetFolder: string;
  } | null>(null);

  const saveMutation = useMutation({
    mutationFn: saveSortRules,
    onSuccess: (res) => {
      queryClient.setQueryData(queryKeys.sortRules(), res);
    },
  });
  const importMutation = useMutation({ mutationFn: importSortRulesXml });
  const saving = saveMutation.isPending;
  const importing = importMutation.isPending;

  const testState = useSortRuleTest({
    isOpen,
    folder: currentFolder,
  });

  const handleReorderRules = useCallback(
    (fromIndex: number, toIndex: number) => {
      setRules((prev) => {
        if (fromIndex < 0 || fromIndex >= prev.length || toIndex < 0 || toIndex >= prev.length) {
          return prev;
        }
        const next = [...prev];
        const [item] = next.splice(fromIndex, 1);
        next.splice(toIndex, 0, item);
        return next;
      });
      setDirty(true);
      testState.markRulesDirty();
    },
    [testState]
  );

  const { rulesScrollRef, ruleCardRefs, dragState, startRuleDrag } = useSortRuleDrag({
    rulesCount: rules.length,
    onReorder: handleReorderRules,
  });

  useEffect(() => {
    if (!isOpen) return;
    setEditingState(null);
    setActiveTab('rules');
    setExpandedSampleKey(null);
    setAddedCandidateDomains({});
    setAddingCandidateDomain(null);
    setShowDiscardConfirm(false);
    setPendingImportFile(null);
  }, [isOpen]);

  useEffect(() => {
    if (!isOpen) return;
    let cancelled = false;
    setLoading(true);
    setErrorMsg('');
    setDirty(false);
    queryClient
      .fetchQuery(sortRulesQuery())
      .then((res) => {
        if (cancelled) return;
        const { rules: sanitized, changed } = sanitizeRulesForFolders(
          res.rules,
          availableFoldersRef.current,
          hasFoldersLoadedRef.current
        );
        setRules(sanitized);
        setMaxRules(res.maxRules || 50);
        if (changed) {
          setDirty(true);
        }
      })
      .catch((err) => {
        if (cancelled) return;
        setErrorMsg(err instanceof Error ? err.message : '振り分けルールの取得に失敗しました');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [isOpen, queryClient]);

  const openNewRuleForm = (
    initialValue = '',
    sourceDomain: string | null = null,
    initialField: SortRuleField = 'FROM_DOMAIN'
  ) => {
    if (rules.length >= maxRules) {
      setErrorMsg(`ルールは最大${maxRules}件までです`);
      return;
    }
    setErrorMsg('');
    setAddingCandidateDomain(sourceDomain);
    setEditingState({
      index: -1,
      initialConditions: [{ field: initialField, value: initialValue, caseSensitive: false }],
      initialTargetFolder: availableFolders[0]?.fullName || '',
    });
  };

  const openEditRuleForm = (index: number) => {
    const target = rules[index];
    if (!target) return;
    setErrorMsg('');
    setAddingCandidateDomain(null);
    const matched = availableFolders.find(
      (f) => f.fullName.toLowerCase() === target.targetFolder.trim().toLowerCase()
    );
    setEditingState({
      index,
      initialConditions: target.conditions.map((c) => ({ ...c })),
      initialTargetFolder: matched ? matched.fullName : '',
    });
  };

  const handleSubmitRuleDraft = (conditions: SortRuleCondition[], targetFolder: string) => {
    if (!editingState) return;
    const isEdit = editingState.index >= 0;
    const newRule: SortRule = {
      id: isEdit ? rules[editingState.index].id : createClientRuleId(),
      conditions,
      targetFolder,
      enabled: isEdit ? rules[editingState.index].enabled !== false : true,
    };

    if (!isEdit) {
      setRules((prev) => [...prev, newRule]);
      if (addingCandidateDomain) {
        const displayFolder = resolveFolderLabel(folders, targetFolder).label;
        setAddedCandidateDomains((prev) => ({
          ...prev,
          [addingCandidateDomain]: displayFolder,
        }));
      }
    } else {
      setRules((prev) => prev.map((r, i) => (i === editingState.index ? newRule : r)));
    }
    setAddingCandidateDomain(null);
    setDirty(true);
    testState.markRulesDirty();
    setEditingState(null);
  };

  const handleMoveRule = (index: number, delta: -1 | 1) => {
    const target = index + delta;
    if (target < 0 || target >= rules.length) return;
    const next = [...rules];
    const [item] = next.splice(index, 1);
    next.splice(target, 0, item);
    setRules(next);
    setDirty(true);
    testState.markRulesDirty();
  };

  const handleDeleteRule = (index: number) => {
    setRules((prev) => prev.filter((_, i) => i !== index));
    setDirty(true);
    testState.markRulesDirty();
  };

  const handleToggleRuleEnabled = (index: number) => {
    const target = rules[index];
    if (!target || !target.targetFolder.trim()) return;
    setRules((prev) =>
      prev.map((r, i) => (i === index ? { ...r, enabled: r.enabled === false } : r))
    );
    setDirty(true);
    testState.markRulesDirty();
  };

  const handleSaveAll = async (dispatchAfterSave = false) => {
    setSavingMode(dispatchAfterSave ? 'dispatch' : 'save');
    setErrorMsg('');
    try {
      const res = await saveMutation.mutateAsync(rules);
      setRules(res.rules || []);
      setDirty(false);
      if (dispatchAfterSave) {
        onClose();
        onSaveAndDispatch?.();
      } else {
        onShowToast?.('振り分けルールを保存しました');
        onClose();
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : '振り分けルールの保存に失敗しました');
    } finally {
      setSavingMode(null);
    }
  };

  const handleConfirmXmlImport = async () => {
    const file = pendingImportFile;
    if (!file) return;
    setPendingImportFile(null);
    setErrorMsg('');
    try {
      const res = await importMutation.mutateAsync(file);
      const { rules: sanitized } = sanitizeRulesForFolders(
        res.rules,
        availableFoldersRef.current,
        hasFoldersLoadedRef.current
      );
      setRules(sanitized);
      setDirty(true);
      testState.markRulesDirty();
      onShowToast?.(`XMLから ${sanitized.length} 件のルールを取り込みました（「保存」で確定）`);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'XMLインポートに失敗しました');
    }
  };

  const handleExportXml = async () => {
    setExporting(true);
    setErrorMsg('');
    try {
      const blob = await exportSortRulesXml(dirty ? rules : undefined);
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'sort-rules.xml';
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
      onShowToast?.('振り分けルールをXMLでエクスポートしました');
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'XMLエクスポートに失敗しました');
    } finally {
      setExporting(false);
    }
  };

  const handleRequestClose = () => {
    if (dirty) {
      setShowDiscardConfirm(true);
    } else {
      onClose();
    }
  };

  const matchedRuleCount = rules.filter(
    (rule, idx) => (testState.ruleHitCounts[rule.id || `index:${idx}`] || 0) > 0
  ).length;
  const folderDisp =
    currentFolderDisplayName || (currentFolder ? formatFolderDisplayName(currentFolder) : '');

  const handleCloseTestPanel = () => {
    testState.resetTest();
    setActiveTab('rules');
    setExpandedSampleKey(null);
  };

  return (
    <>
      <Modal
        isOpen={isOpen}
        onClose={handleRequestClose}
        ariaLabelledBy="sort-rule-modal-title"
        backdropClassName={styles.backdrop}
        dialogClassName={styles.dialog}
      >
        {/* ヘッダー */}
        <div className={styles.header}>
          <div className={styles.heading}>
            <h2 id="sort-rule-modal-title" className={styles.title}>
              振り分け設定
            </h2>
            <span className={styles.ruleCount}>
              {rules.length}/{maxRules}件
            </span>
          </div>
          <ModalCloseButton
            onClick={handleRequestClose}
            title="閉じる"
            className={styles.closeButton}
          />
        </div>

        {/* エラー表示 */}
        {errorMsg && (
          <div role="alert" className={styles.error}>
            {errorMsg}
          </div>
        )}

        {/* 本文エリア */}
        {loading ? (
          <div className={styles.loading}>読み込み中...</div>
        ) : (
          <div className={styles.body}>
            <SortRuleToolbar
              currentFolder={currentFolder}
              folderDisp={folderDisp}
              activeTab={activeTab}
              setActiveTab={setActiveTab}
              matchedRuleCount={matchedRuleCount}
              rulesCount={rules.length}
              maxRules={maxRules}
              saving={saving}
              importing={importing}
              exporting={exporting}
              loading={loading}
              testState={testState}
              onRunTest={() => void testState.runTest(rules)}
              onCloseTestPanel={handleCloseTestPanel}
              onOpenNewRule={() => openNewRuleForm()}
              onSelectXmlFile={(file) => setPendingImportFile(file)}
              onExportXml={() => void handleExportXml()}
            />

            <SortRuleListTab
              active={activeTab === 'rules'}
              rules={rules}
              folders={folders}
              archiveFolder={archiveFolder}
              archiveFolderName={archiveFolderName}
              testState={testState}
              expandedSampleKey={expandedSampleKey}
              setExpandedSampleKey={setExpandedSampleKey}
              rulesScrollRef={rulesScrollRef}
              ruleCardRefs={ruleCardRefs}
              dragState={dragState}
              onStartRuleDrag={startRuleDrag}
              onToggleRuleEnabled={handleToggleRuleEnabled}
              onMoveRule={handleMoveRule}
              onEditRule={openEditRuleForm}
              onDeleteRule={handleDeleteRule}
            />

            {/* タブ2: 差出人候補（独立スクロールコンテナ） */}
            <div
              hidden={activeTab !== 'domains'}
              className={styles.candidatesTab}
            >
              <SortRuleCandidatesTab
                isRunning={testState.isRunning}
                unmatchedCount={testState.unmatchedCount}
                displayedDomains={testState.displayedDomains}
                omittedDomainCount={testState.omittedDomainCount}
                isRuleLimitReached={rules.length >= maxRules}
                addedDomains={addedCandidateDomains}
                onAddRuleForDomain={(domain) => openNewRuleForm(domain, domain)}
              />
            </div>
          </div>
        )}

        {/* フッター */}
        <div className={styles.footer}>
          <button
            type="button"
            className={`btn btn-secondary ${styles.footerButton}`}
            onClick={handleRequestClose}
          >
            キャンセル
          </button>
          <button
            type="button"
            className={`btn btn-primary ${styles.saveOnlyButton}`}
            disabled={saving || importing || loading}
            onClick={() => void handleSaveAll(false)}
          >
            {savingMode === 'save' ? '保存中...' : '保存'}
          </button>
          {canDispatchCurrentFolder && (
            <button
              type="button"
              className={`btn btn-primary ${styles.saveButton}`}
              disabled={saving || importing || loading}
              onClick={() => void handleSaveAll(true)}
            >
              {savingMode === 'dispatch' ? '保存中...' : '保存・振り分け'}
            </button>
          )}
        </div>

        {/* ルール追加・編集モーダル（一覧を消さずに重ねて表示） */}
        {editingState !== null && (
          <SortRuleEditorModal
            editingIndex={editingState.index}
            initialConditions={editingState.initialConditions}
            initialTargetFolder={editingState.initialTargetFolder}
            availableFolders={availableFolders}
            onCancel={() => {
              setEditingState(null);
              setAddingCandidateDomain(null);
            }}
            onSubmit={handleSubmitRuleDraft}
          />
        )}

        {/* 確認モーダルは内側に置き、Escape で手前だけが閉じるようにする */}
        <ConfirmModal
          isOpen={pendingImportFile !== null}
          title="XMLインポートの確認"
          message={
            pendingImportFile
              ? `「${pendingImportFile.name}」を取り込みます。現在の振り分けルールはすべて上書きされます。よろしいですか？`
              : ''
          }
          confirmLabel="上書きインポート"
          cancelLabel="キャンセル"
          isDanger
          onConfirm={() => void handleConfirmXmlImport()}
          onCancel={() => setPendingImportFile(null)}
        />

        <ConfirmModal
          isOpen={showDiscardConfirm}
          title="変更の破棄"
          message="未保存のルール変更があります。変更を破棄して閉じますか？"
          confirmLabel="破棄して閉じる"
          cancelLabel="編集を続ける"
          isDanger
          onConfirm={() => {
            setShowDiscardConfirm(false);
            onClose();
          }}
          onCancel={() => setShowDiscardConfirm(false)}
        />
      </Modal>

      {dragState && rules[dragState.fromIndex] && (
        <SortRuleDragOverlay
          fromIndex={dragState.fromIndex}
          clientX={dragState.clientX}
          clientY={dragState.clientY}
          targetFolder={rules[dragState.fromIndex].targetFolder}
          folderLabel={resolveFolderLabel(folders, rules[dragState.fromIndex].targetFolder)}
        />
      )}
    </>
  );
}
