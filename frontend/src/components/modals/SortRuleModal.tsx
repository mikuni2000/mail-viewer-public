import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Modal } from '../common/Modal';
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
        backdropStyle={{ zIndex: 1000, padding: '12px' }}
        dialogStyle={{
          width: '100%',
          maxWidth: '720px',
          height: '88dvh',
          maxHeight: '88dvh',
          display: 'flex',
          flexDirection: 'column',
          overflow: 'hidden',
          padding: 0,
        }}
      >
        {/* ヘッダー */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            padding: '12px 14px',
            borderBottom: '1px solid var(--border-color)',
            flexShrink: 0,
            gap: '8px',
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px', minWidth: 0 }}>
            <h2
              id="sort-rule-modal-title"
              style={{
                margin: 0,
                fontSize: '1.05rem',
                fontWeight: 600,
                color: 'var(--text-primary)',
                whiteSpace: 'nowrap',
              }}
            >
              振り分け設定
            </h2>
            <span
              style={{
                fontSize: '0.75rem',
                color: 'var(--text-muted)',
                whiteSpace: 'nowrap',
              }}
            >
              {rules.length}/{maxRules}件
            </span>
          </div>
          <button
            type="button"
            onClick={handleRequestClose}
            style={{
              background: 'transparent',
              border: 'none',
              fontSize: '1.15rem',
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

        {/* エラー表示 */}
        {errorMsg && (
          <div
            role="alert"
            style={{
              margin: '12px 14px 0',
              padding: '10px 12px',
              borderRadius: '6px',
              backgroundColor: 'rgba(239, 68, 68, 0.12)',
              border: '1px solid rgba(239, 68, 68, 0.4)',
              color: '#ef4444',
              fontSize: '0.85rem',
              flexShrink: 0,
            }}
          >
            {errorMsg}
          </div>
        )}

        {/* 本文エリア */}
        {loading ? (
          <div
            style={{
              padding: '14px 16px',
              overflowY: 'auto',
              flex: 1,
            }}
          >
            <div style={{ padding: '32px 0', textAlign: 'center', color: 'var(--text-muted)', fontSize: '0.9rem' }}>
              読み込み中...
            </div>
          </div>
        ) : (
          <div style={{ display: 'flex', flexDirection: 'column', flex: 1, minHeight: 0 }}>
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
              style={{
                padding: '12px 14px',
                overflowY: 'auto',
                flex: 1,
                display: activeTab === 'domains' ? 'block' : 'none',
              }}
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
        <div
          style={{
            display: 'flex',
            justifyContent: 'flex-end',
            alignItems: 'center',
            gap: '6px',
            flexWrap: 'nowrap',
            padding: '12px 14px',
            borderTop: '1px solid var(--border-color)',
            flexShrink: 0,
          }}
        >
          <button
            type="button"
            className="btn btn-secondary"
            onClick={handleRequestClose}
            style={{
              padding: '7px 10px',
              fontSize: '0.8rem',
              whiteSpace: 'nowrap',
            }}
          >
            キャンセル
          </button>
          <button
            type="button"
            className="btn btn-primary"
            disabled={saving || importing || loading}
            onClick={() => void handleSaveAll(false)}
            style={{
              padding: '7px 12px',
              fontSize: '0.8rem',
              fontWeight: 600,
              whiteSpace: 'nowrap',
              opacity: saving || importing || loading ? 0.6 : 1,
              cursor: saving || importing || loading ? 'not-allowed' : 'pointer',
            }}
          >
            {savingMode === 'save' ? '保存中...' : '保存'}
          </button>
          {canDispatchCurrentFolder && (
            <button
              type="button"
              className="btn btn-primary"
              disabled={saving || importing || loading}
              onClick={() => void handleSaveAll(true)}
              style={{
                padding: '7px 10px',
                fontSize: '0.8rem',
                fontWeight: 600,
                whiteSpace: 'nowrap',
                opacity: saving || importing || loading ? 0.6 : 1,
                cursor: saving || importing || loading ? 'not-allowed' : 'pointer',
              }}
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
      </Modal>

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
