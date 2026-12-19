'use client';

import React, { useRef, useState } from 'react';
import { MoreVerticalIcon } from '../common/MailIcons';
import { MenuItem } from '../common/MenuItem';
import { useMenuDismiss } from '../../hooks/useMenuDismiss';
import { useSortRuleTest } from '../../hooks/useSortRuleTest';

export interface SortRuleToolbarProps {
  currentFolder?: string;
  folderDisp: string;
  activeTab: 'rules' | 'domains';
  setActiveTab: (tab: 'rules' | 'domains') => void;
  matchedRuleCount: number;
  rulesCount: number;
  maxRules: number;
  saving: boolean;
  importing: boolean;
  exporting: boolean;
  loading: boolean;
  testState: ReturnType<typeof useSortRuleTest>;
  onRunTest: () => void;
  onCloseTestPanel: () => void;
  onOpenNewRule: () => void;
  onSelectXmlFile: (file: File) => void;
  onExportXml: () => void;
}

export function SortRuleToolbar({
  currentFolder,
  folderDisp,
  activeTab,
  setActiveTab,
  matchedRuleCount,
  rulesCount,
  maxRules,
  saving,
  importing,
  exporting,
  loading,
  testState,
  onRunTest,
  onCloseTestPanel,
  onOpenNewRule,
  onSelectXmlFile,
  onExportXml,
}: SortRuleToolbarProps) {
  const [isXmlMenuOpen, setIsXmlMenuOpen] = useState<boolean>(false);
  const xmlMenuRef = useRef<HTMLDivElement>(null);
  const fileInputRef = useRef<HTMLInputElement>(null);

  useMenuDismiss({
    isOpen: isXmlMenuOpen,
    onClose: () => setIsXmlMenuOpen(false),
    refs: [xmlMenuRef],
  });

  const handleXmlFileSelected = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    onSelectXmlFile(file);
  };

  return (
    <div
      style={{
        padding: '10px 14px',
        borderBottom: '1px solid var(--border-color)',
        backgroundColor: 'var(--bg-subtle)',
        display: 'flex',
        flexDirection: 'column',
        gap: '10px',
        flexShrink: 0,
      }}
    >
      {currentFolder && testState.hasTestResult && (
        <div
          style={{
            padding: '8px 10px',
            borderRadius: '8px',
            border: '1px solid var(--border-color)',
            backgroundColor: 'var(--bg-card)',
            display: 'flex',
            flexDirection: 'column',
            gap: '6px',
          }}
        >
          {testState.phase === 'loading-uids' && (
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '8px' }}>
              <span style={{ fontSize: '0.82rem', color: 'var(--text-secondary)' }}>
                ⏳ 対象のメール一覧を取得中...
              </span>
              <div style={{ display: 'flex', alignItems: 'center', gap: '6px', flexShrink: 0 }}>
                <button
                  type="button"
                  className="btn btn-secondary"
                  style={{ padding: '3px 10px', fontSize: '0.76rem' }}
                  onClick={testState.abortTest}
                >
                  中止
                </button>
                {testState.rulesDirtySinceTest && (
                  <button
                    type="button"
                    className="btn btn-primary"
                    style={{ padding: '3px 10px', fontSize: '0.76rem' }}
                    onClick={onRunTest}
                  >
                    再テスト
                  </button>
                )}
                <button
                  type="button"
                  className="btn btn-secondary"
                  style={{ padding: '3px 10px', fontSize: '0.76rem' }}
                  onClick={onCloseTestPanel}
                >
                  閉じる
                </button>
              </div>
            </div>
          )}

          {(testState.phase === 'testing' ||
            testState.phase === 'completed' ||
            testState.phase === 'aborted') && (
            <>
              <div
                style={{
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                  fontSize: '0.8rem',
                  color: 'var(--text-secondary)',
                  flexWrap: 'wrap',
                  gap: '6px',
                }}
              >
                <span>
                  {testState.phase === 'testing' && (
                    <>⏳ 検証中: {testState.processedCount.toLocaleString()} / {testState.totalUids.toLocaleString()} 件 ({testState.progressPercent}%)</>
                  )}
                  {testState.phase === 'completed' && (
                    <>✅ 完了: {testState.processedCount.toLocaleString()} 件（一致 {testState.matchedTotal.toLocaleString()} / 不一致 {testState.unmatchedCount.toLocaleString()}）</>
                  )}
                  {testState.phase === 'aborted' && (
                    <>⏹ 中止: {testState.processedCount.toLocaleString()} / {testState.totalUids.toLocaleString()} 件まで検証</>
                  )}
                </span>
                <div style={{ display: 'flex', alignItems: 'center', gap: '6px', flexShrink: 0 }}>
                  <span style={{ fontSize: '0.72rem', color: 'var(--text-muted)' }}>
                    キャッシュ: {testState.cachedCount.toLocaleString()} / 新規: {testState.fetchedCount.toLocaleString()}
                  </span>
                  {testState.isRunning && (
                    <button
                      type="button"
                      className="btn btn-secondary"
                      style={{ padding: '2px 10px', fontSize: '0.74rem' }}
                      onClick={testState.abortTest}
                    >
                      中止
                    </button>
                  )}
                  {(!testState.isRunning || testState.rulesDirtySinceTest) && (
                    <button
                      type="button"
                      className={`btn ${testState.rulesDirtySinceTest ? 'btn-primary' : 'btn-secondary'}`}
                      style={{ padding: '2px 10px', fontSize: '0.74rem' }}
                      onClick={onRunTest}
                    >
                      再テスト
                    </button>
                  )}
                  <button
                    type="button"
                    className="btn btn-secondary"
                    style={{ padding: '2px 10px', fontSize: '0.74rem' }}
                    onClick={onCloseTestPanel}
                  >
                    閉じる
                  </button>
                </div>
              </div>
              <div
                style={{
                  width: '100%',
                  height: '5px',
                  borderRadius: '999px',
                  backgroundColor: 'var(--border-color)',
                  overflow: 'hidden',
                }}
              >
                <div
                  style={{
                    width: `${testState.phase === 'completed' ? 100 : testState.progressPercent}%`,
                    height: '100%',
                    backgroundColor: 'var(--accent-color, #2563eb)',
                    transition: 'width 0.2s ease',
                  }}
                />
              </div>
            </>
          )}

          {testState.phase === 'error' && (
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '8px' }}>
              <span style={{ fontSize: '0.82rem', color: '#ef4444' }}>
                ⚠️ {testState.errorMsg}
              </span>
              <div style={{ display: 'flex', alignItems: 'center', gap: '6px', flexShrink: 0 }}>
                <button
                  type="button"
                  className="btn btn-secondary"
                  style={{ padding: '3px 10px', fontSize: '0.76rem' }}
                  onClick={onRunTest}
                >
                  再テスト
                </button>
                <button
                  type="button"
                  className="btn btn-secondary"
                  style={{ padding: '3px 10px', fontSize: '0.76rem' }}
                  onClick={onCloseTestPanel}
                >
                  閉じる
                </button>
              </div>
            </div>
          )}
        </div>
      )}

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
            gap: '6px',
            flexWrap: 'nowrap',
            minWidth: 0,
          }}
        >
          {testState.hasTestResult ? (
            <>
              <button
                type="button"
                className={`btn ${activeTab === 'rules' ? 'btn-primary' : 'btn-secondary'}`}
                style={{ padding: '4px 10px', fontSize: '0.76rem', whiteSpace: 'nowrap' }}
                onClick={() => setActiveTab('rules')}
              >
                テスト結果 ({matchedRuleCount})
              </button>
              <button
                type="button"
                className={`btn ${activeTab === 'domains' ? 'btn-primary' : 'btn-secondary'}`}
                style={{ padding: '4px 10px', fontSize: '0.76rem', whiteSpace: 'nowrap' }}
                onClick={() => setActiveTab('domains')}
              >
                差出人候補 ({testState.sortedDomains.length})
              </button>
            </>
          ) : (
            currentFolder && (
              <button
                type="button"
                className="btn btn-test"
                disabled={saving || importing || loading}
                title={`「${folderDisp}」で振り分けテスト・候補を取得（メール移動なし）`}
                style={{
                  padding: '5px 10px',
                  fontSize: '0.74rem',
                  fontWeight: 600,
                  whiteSpace: 'nowrap',
                  minWidth: 0,
                  overflow: 'hidden',
                  textOverflow: 'ellipsis',
                }}
                onClick={() => {
                  setIsXmlMenuOpen(false);
                  onRunTest();
                }}
              >
                テスト・候補を取得
              </button>
            )
          )}
        </div>

        {!testState.hasTestResult && (
          <div style={{ display: 'flex', gap: '6px', flexWrap: 'nowrap', alignItems: 'center', flexShrink: 0 }}>
            <input
              ref={fileInputRef}
              type="file"
              accept=".xml,text/xml,application/xml"
              style={{ display: 'none' }}
              onChange={handleXmlFileSelected}
            />
            <button
              type="button"
              disabled={rulesCount >= maxRules || importing || saving || exporting}
              onClick={onOpenNewRule}
              style={{
                padding: '5px 8px',
                borderRadius: '6px',
                border: 'none',
                backgroundColor:
                  rulesCount >= maxRules ? 'var(--border-color)' : 'var(--accent-color, #2563eb)',
                color: '#ffffff',
                fontSize: '0.74rem',
                fontWeight: 500,
                whiteSpace: 'nowrap',
                cursor: rulesCount >= maxRules ? 'not-allowed' : 'pointer',
              }}
            >
              ＋ ルール追加
            </button>
            <div ref={xmlMenuRef} style={{ position: 'relative' }}>
              <button
                type="button"
                disabled={importing || exporting || saving}
                aria-expanded={isXmlMenuOpen}
                aria-haspopup="menu"
                aria-label="XMLメニュー"
                title={importing || exporting ? 'XML処理中...' : 'XMLインポート / エクスポート'}
                onClick={() => setIsXmlMenuOpen((prev) => !prev)}
                style={{
                  width: '28px',
                  height: '28px',
                  padding: 0,
                  borderRadius: '6px',
                  border: '1px solid var(--border-color)',
                  backgroundColor: 'var(--bg-secondary)',
                  color: 'var(--text-primary)',
                  display: 'inline-flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  cursor: importing || exporting || saving ? 'not-allowed' : 'pointer',
                  opacity: importing || exporting || saving ? 0.6 : 1,
                }}
              >
                <MoreVerticalIcon size={15} />
              </button>
              {isXmlMenuOpen && (
                <div
                  role="menu"
                  style={{
                    position: 'absolute',
                    top: 'calc(100% + 4px)',
                    right: 0,
                    minWidth: '160px',
                    backgroundColor: 'var(--bg-card)',
                    border: '1px solid var(--border-color)',
                    borderRadius: '8px',
                    boxShadow: '0 10px 25px rgba(0, 0, 0, 0.2)',
                    padding: '4px',
                    zIndex: 30,
                  }}
                >
                  <MenuItem
                    label="XMLインポート..."
                    disabled={importing || saving || exporting}
                    onClick={() => {
                      setIsXmlMenuOpen(false);
                      fileInputRef.current?.click();
                    }}
                    style={{ padding: '7px 10px', width: '100%', textAlign: 'left', fontSize: '0.8rem' }}
                  />
                  <MenuItem
                    label="XMLエクスポート"
                    disabled={exporting || importing || saving}
                    onClick={() => {
                      setIsXmlMenuOpen(false);
                      onExportXml();
                    }}
                    style={{ padding: '7px 10px', width: '100%', textAlign: 'left', fontSize: '0.8rem' }}
                  />
                </div>
              )}
            </div>
          </div>
        )}
      </div>

      {testState.rulesDirtySinceTest && (
        <div style={{ fontSize: '0.74rem', color: 'var(--accent-text)', fontWeight: 600 }}>
          ルールが変更されました（「再テスト」で最新のテスト結果と候補を更新できます）
        </div>
      )}
    </div>
  );
}
