import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Modal, ModalCloseButton } from '../common/Modal';
import { Menu } from '../common/Menu';
import { MenuItem } from '../common/MenuItem';
import { ChevronDownIcon, MoreVerticalIcon } from '../common/MailIcons';
import { Tabs } from '../common/Tabs';
import {
  FolderInfo,
  isSentOrDraftsFolder,
  isTrashFolder,
  SortRule,
} from '../../types/mail';
import { exportSortRulesXml, importSortRulesXml, saveSortRules } from '../../api/mailService';
import { queryKeys, sortRulesQuery } from '../../api/queries';
import { useSortRuleSenders } from '../../hooks/useSortRuleSenders';
import {
  buildSenderTree,
  enclosingDomains,
  SenderNode,
  SortDecisions,
  toDecisions,
  toRules,
} from '../../utils/sortRuleTree';
import { ConfirmModal } from './ConfirmModal';
import { SenderAddModal } from './SenderAddModal';
import { SortTargetSelect } from './SortTargetSelect';
import styles from './SortRuleModal.module.css';

/** 一度に表示する最初の段の行数。数千件のメールがあるフォルダーでも操作が重くならないようにする */
const PAGE_SIZE = 100;
/** 段が深い行ほど背景色を強くする */
const DEPTH_CLASS = ['', styles.depth1, styles.depth2];

export interface SortRuleModalProps {
  isOpen: boolean;
  folders: FolderInfo[];
  onClose: () => void;
  onSaved?: () => void;
  onSaveAndDispatch?: () => void;
  saveAndDispatchLabel?: string;
  onShowToast?: (message: string) => void;
  currentFolder?: string;
}

const errorText = (err: unknown, fallback: string) => (err instanceof Error ? err.message : fallback);

interface SenderListProps {
  nodes: SenderNode[];
  depth?: number;
  showCount: boolean;
  decisions: SortDecisions;
  openDomains: ReadonlySet<string>;
  targetFolders: FolderInfo[];
  onDecide: (value: string, targetFolder: string) => void;
  onToggle: (domain: string) => void;
}

function SenderRows({ nodes, depth = 0, ...shared }: SenderListProps) {
  const { showCount, decisions, openDomains, targetFolders, onDecide, onToggle } = shared;
  return nodes.map(({ value, count, children }) => {
    const isOpen = openDomains.has(value);
    const inheritedDomain = enclosingDomains(value).find((domain) => decisions[domain]);
    return (
      <React.Fragment key={value}>
        <li
          data-sender={value}
          className={`${styles.row} ${DEPTH_CLASS[Math.min(depth, DEPTH_CLASS.length - 1)]}`}
          style={{ '--depth': depth } as React.CSSProperties}
        >
          {children.length > 0 ? (
            <button
              type="button"
              aria-label={`${value} の中を表示`}
              aria-expanded={isOpen}
              className={styles.toggle}
              onClick={() => onToggle(value)}
            >
              <ChevronDownIcon className={isOpen ? undefined : styles.closedIcon} />
            </button>
          ) : (
            <span className={styles.toggle} />
          )}
          <span className={styles.sender}>{value}</span>
          {showCount && <span className={styles.count}>{count.toLocaleString()} 件</span>}
          <SortTargetSelect
            ariaLabel={`${value}の振り分け先`}
            value={decisions[value] ?? ''}
            inherited={
              inheritedDomain
                ? { domain: inheritedDomain, targetFolder: decisions[inheritedDomain] }
                : undefined
            }
            targetFolders={targetFolders}
            onChange={(targetFolder) => onDecide(value, targetFolder)}
          />
        </li>
        {isOpen && <SenderRows nodes={children} depth={depth + 1} {...shared} />}
      </React.Fragment>
    );
  });
}

/** 差出人ごとに振り分け先を決める画面。ここではメールは動かさない。 */
export function SortRuleModal({
  isOpen,
  folders,
  onClose,
  onSaved,
  onSaveAndDispatch,
  saveAndDispatchLabel = '保存後に全件振り分け',
  onShowToast,
  currentFolder = 'INBOX',
}: SortRuleModalProps) {
  const queryClient = useQueryClient();
  const [view, setView] = useState<'folder' | 'saved'>('saved');
  const currentRole = folders.find((f) => f.fullName === currentFolder)?.role;
  const isExcludedFolder =
    isSentOrDraftsFolder(currentFolder, currentRole) || isTrashFolder(currentFolder, currentRole);
  // 差出人の取得には時間がかかるため、選ばれるまで始めない。始めたら、表示を切り替えても続ける
  const [isFolderRequested, setIsFolderRequested] = useState(false);
  const senderState = useSortRuleSenders(
    isOpen && isFolderRequested && !isExcludedFolder,
    currentFolder
  );
  const [decisions, setDecisions] = useState<SortDecisions | null>(null);
  // 「設定一覧」に並べておく行。未設定に戻した行や、追加したばかりで未設定の行も消えないようにする
  const [savedRows, setSavedRows] = useState<string[]>([]);
  // 中の行を表示しているドメイン。設定が隠れないよう、設定を含むドメインは最初から開いておく
  const [openDomains, setOpenDomains] = useState<ReadonlySet<string>>(new Set());
  const [isAdding, setIsAdding] = useState(false);
  // 追加した行はどこに並ぶか分かりにくいため、その選択欄へ移動する
  const [addedValue, setAddedValue] = useState<string | null>(null);
  const bodyRef = useRef<HTMLDivElement>(null);
  const [maxRules, setMaxRules] = useState(0);
  const [dirty, setDirty] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');
  const [visibleCount, setVisibleCount] = useState(PAGE_SIZE);
  const [isXmlMenuOpen, setIsXmlMenuOpen] = useState(false);
  const [pendingImportFile, setPendingImportFile] = useState<File | null>(null);
  const [showDiscardConfirm, setShowDiscardConfirm] = useState(false);
  const [dispatchAfterSave, setDispatchAfterSave] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const saveMutation = useMutation({
    mutationFn: saveSortRules,
    onSuccess: (res) => queryClient.setQueryData(queryKeys.sortRules(), res),
  });
  const importMutation = useMutation({ mutationFn: importSortRulesXml });
  const exportMutation = useMutation({ mutationFn: exportSortRulesXml });
  const busy = saveMutation.isPending || importMutation.isPending || exportMutation.isPending;

  const showRules = (rules: SortRule[]) => {
    const values = rules.map((rule) => rule.value);
    setDecisions(toDecisions(rules));
    setSavedRows(values);
    setOpenDomains(new Set(values.flatMap(enclosingDomains)));
  };

  useEffect(() => {
    if (!isOpen) {
      setView('saved');
      setIsFolderRequested(false);
      return;
    }
    let cancelled = false;
    setDecisions(null);
    setDirty(false);
    setErrorMsg('');
    setVisibleCount(PAGE_SIZE);
    setPendingImportFile(null);
    setIsAdding(false);
    setShowDiscardConfirm(false);
    setDispatchAfterSave(false);
    queryClient
      .fetchQuery(sortRulesQuery())
      .then((res) => {
        if (cancelled) return;
        showRules(res.rules);
        setMaxRules(res.maxRules);
      })
      .catch((err) => {
        if (!cancelled) setErrorMsg(errorText(err, '振り分け設定の取得に失敗しました'));
      });
    return () => {
      cancelled = true;
    };
  }, [isOpen, queryClient]);

  const targetFolders = useMemo(
    () => folders.filter((f) => f.holdsMessages && !isSentOrDraftsFolder(f.fullName, f.role)),
    [folders]
  );
  // 集計の途中で並びが変わると選び間違えるため、一覧は集計を終えてから出す
  const tree = useMemo(() => {
    const values = [...savedRows, ...Object.keys(decisions ?? {})];
    if (view === 'saved') return buildSenderTree([], values);
    // 届いた差出人に効いているドメインの設定は、そのドメインからメールが届いていなくても並べる
    const senders = senderState.loading ? [] : senderState.senders;
    const domains = new Set(senders.flatMap(({ address }) => enclosingDomains(address)));
    return buildSenderTree(senders, values.filter((value) => domains.has(value)));
  }, [view, senderState.loading, senderState.senders, savedRows, decisions]);

  useEffect(() => {
    if (!addedValue) return;
    const rows = Array.from(bodyRef.current?.querySelectorAll<HTMLElement>('[data-sender]') ?? []);
    const row = rows.find((element) => element.dataset.sender === addedValue);
    if (row) {
      row.querySelector<HTMLElement>('[role="combobox"]')?.focus();
      setAddedValue(null);
    } else {
      // まだ「さらに表示」の先にある
      setVisibleCount(tree.length);
    }
  }, [addedValue, tree, visibleCount]);

  const rules = useMemo(() => toRules(decisions ?? {}), [decisions]);
  const isOverLimit = decisions !== null && rules.length > maxRules;
  const viewTabs = useMemo(
    () => [
      {
        value: 'saved' as const,
        label: decisions !== null && maxRules > 0 ? `設定一覧 (${rules.length}/${maxRules})` : '設定一覧',
      },
      { value: 'folder' as const, label: 'フォルダーから追加' },
    ],
    [decisions, maxRules, rules.length]
  );

  const handleDecide = (value: string, targetFolder: string) => {
    setDirty(true);
    setDecisions((prev) => {
      const next = { ...prev };
      if (targetFolder) next[value] = targetFolder;
      else delete next[value];
      return next;
    });
  };

  const handleToggle = (domain: string) =>
    setOpenDomains((prev) => {
      const next = new Set(prev);
      if (!next.delete(domain)) next.add(domain);
      return next;
    });

  const handleAdd = (value: string) => {
    setIsAdding(false);
    setSavedRows((prev) => [...prev, value]);
    setOpenDomains((prev) => new Set([...prev, ...enclosingDomains(value)]));
    setAddedValue(value);
  };

  const handleSave = async () => {
    setErrorMsg('');
    try {
      await saveMutation.mutateAsync(rules);
      onShowToast?.('振り分け設定を保存しました');
      onSaved?.();
      onClose();
      if (dispatchAfterSave) {
        onSaveAndDispatch?.();
      }
    } catch (err) {
      setErrorMsg(errorText(err, '振り分け設定の保存に失敗しました'));
    }
  };

  const handleImport = async (file: File) => {
    setPendingImportFile(null);
    setErrorMsg('');
    try {
      const res = await importMutation.mutateAsync(file);
      showRules(res.rules);
      setView('saved');
      setDirty(true);
      if (res.skippedValues.length > 0) {
        setErrorMsg(`フォルダーを使えないため、取り込まなかった差出人があります: ${res.skippedValues.join('、')}`);
      }
      onShowToast?.('XMLを読み込みました（「保存」で確定）');
    } catch (err) {
      setErrorMsg(errorText(err, 'XMLの読み込みに失敗しました'));
    }
  };

  const handleExport = async () => {
    setErrorMsg('');
    try {
      const url = URL.createObjectURL(await exportMutation.mutateAsync(dirty ? rules : undefined));
      const a = document.createElement('a');
      a.href = url;
      a.download = 'sort-rules.xml';
      document.body.appendChild(a);
      a.click();
      a.remove();
      URL.revokeObjectURL(url);
    } catch (err) {
      setErrorMsg(errorText(err, 'XMLの書き出しに失敗しました'));
    }
  };

  const requestClose = () => (dirty ? setShowDiscardConfirm(true) : onClose());
  const { loading, processed, total } = senderState;

  return (
    <Modal
      isOpen={isOpen}
      onClose={requestClose}
      ariaLabelledBy="sort-rule-modal-title"
      backdropClassName={styles.backdrop}
      dialogClassName={styles.dialog}
    >
      <div className={styles.header}>
        <h2 id="sort-rule-modal-title" className={styles.title}>
          振り分け設定
        </h2>
        <div className={styles.headerActions}>
          <input
            ref={fileInputRef}
            type="file"
            accept=".xml,text/xml,application/xml"
            hidden
            onChange={(e) => {
              setPendingImportFile(e.target.files?.[0] ?? null);
              e.target.value = '';
            }}
          />
          <Menu
            isOpen={isXmlMenuOpen}
            onOpenChange={setIsXmlMenuOpen}
            align="end"
            className="action-menu-dropdown"
            trigger={
              <button
                type="button"
                disabled={busy || !decisions}
                aria-label="XMLメニュー"
                title="XMLの読み込み・書き出し"
                className={styles.xmlMenuButton}
              >
                <MoreVerticalIcon size={15} />
              </button>
            }
          >
            <MenuItem label="XMLを読み込む..." onClick={() => fileInputRef.current?.click()} />
            <MenuItem label="XMLに書き出す" onClick={() => void handleExport()} />
          </Menu>
          <ModalCloseButton onClick={requestClose} title="閉じる" />
        </div>
      </div>

      {(errorMsg || isOverLimit) && (
        <div role="alert" className={styles.error}>
          {errorMsg || `設定は最大 ${maxRules} 件までです。未設定に戻すか、ドメインでまとめてください。`}
        </div>
      )}
      {senderState.error && (
        <div role="alert" className={styles.error}>
          {senderState.error}
          <button type="button" className="btn btn-secondary" onClick={() => void senderState.reload()}>
            再試行
          </button>
        </div>
      )}

      <Tabs
        value={view}
        onChange={(next) => {
          setView(next);
          if (next === 'folder') setIsFolderRequested(true);
          setVisibleCount(PAGE_SIZE);
        }}
        items={viewTabs}
        ariaLabel="表示する差出人"
        panelRef={bodyRef}
        panelClassName={styles.body}
      >
        {view === 'folder' && isExcludedFolder ? (
          <div className={styles.message}>このフォルダーのメールは、振り分けの対象外です。</div>
        ) : view === 'folder' && loading ? (
          <div className={styles.message}>
            <p>
              差出人を確認中...
              {total !== null && ` ${processed.toLocaleString()} / ${total.toLocaleString()} 件`}
            </p>
            {total !== null && (
              <>
                <progress className={styles.progress} value={processed} max={total} />
                <button type="button" className="btn btn-secondary" onClick={senderState.stop}>
                  ここまでの結果で決める
                </button>
              </>
            )}
          </div>
        ) : !decisions ? (
          !errorMsg && <div className={styles.message}>読み込み中...</div>
        ) : tree.length === 0 ? (
          <div className={styles.message}>
            {view === 'saved'
              ? '設定はまだありません。'
              : '差出人がありません。'}
          </div>
        ) : (
          <>
            <ul className={styles.list}>
              <SenderRows
                nodes={tree.slice(0, visibleCount)}
                showCount={view === 'folder'}
                decisions={decisions}
                openDomains={openDomains}
                targetFolders={targetFolders}
                onDecide={handleDecide}
                onToggle={handleToggle}
              />
            </ul>
            {tree.length > visibleCount && (
              <button
                type="button"
                className={`btn btn-secondary ${styles.moreButton}`}
                onClick={() => setVisibleCount((prev) => prev + PAGE_SIZE)}
              >
                さらに表示
              </button>
            )}
            {view === 'folder' && senderState.unknownCount > 0 && (
              <p className={styles.note}>
                差出人のアドレスを読み取れないメール（{senderState.unknownCount.toLocaleString()} 件）は、設定の対象外です。
              </p>
            )}
          </>
        )}
        {view === 'saved' && decisions && (
          <div className={styles.row}>
            <button
              type="button"
              className={`btn btn-secondary ${styles.addButton}`}
              onClick={() => setIsAdding(true)}
            >
              差出人を追加する...
            </button>
          </div>
        )}
      </Tabs>

      <div className={styles.footer}>
        {onSaveAndDispatch && !isExcludedFolder && (
          <label className={styles.dispatchOption}>
            <input
              type="checkbox"
              checked={dispatchAfterSave}
              disabled={busy || !decisions || isOverLimit}
              onChange={(e) => setDispatchAfterSave(e.target.checked)}
            />
            <span>{saveAndDispatchLabel}</span>
          </label>
        )}
        <div className={styles.footerActions}>
          <button type="button" className="btn btn-secondary" onClick={requestClose}>
            キャンセル
          </button>
          <button
            type="button"
            className="btn btn-primary"
            disabled={busy || !decisions || isOverLimit}
            onClick={() => void handleSave()}
          >
            {saveMutation.isPending ? '保存中...' : '保存'}
          </button>
        </div>
      </div>

      {/* 入力・確認のモーダルは内側に置き、Escape で手前だけが閉じるようにする */}
      <SenderAddModal
        isOpen={isAdding}
        onAdd={handleAdd}
        onClose={() => setIsAdding(false)}
      />
      <ConfirmModal
        isOpen={pendingImportFile !== null}
        title="XMLの読み込み"
        message={`「${pendingImportFile?.name}」を読み込みます。今の振り分け設定はすべて置き換わります。よろしいですか？`}
        confirmLabel="置き換える"
        isDanger
        onConfirm={() => pendingImportFile && void handleImport(pendingImportFile)}
        onCancel={() => setPendingImportFile(null)}
      />
      <ConfirmModal
        isOpen={showDiscardConfirm}
        title="変更の破棄"
        message="保存していない変更があります。変更を破棄して閉じますか？"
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
  );
}
