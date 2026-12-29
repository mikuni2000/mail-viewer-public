import React, { useRef, useState } from 'react';
import { MoreVerticalIcon } from '../common/MailIcons';
import { Menu } from '../common/Menu';
import { MenuItem } from '../common/MenuItem';
import { useSortRuleTest } from '../../hooks/useSortRuleTest';
import styles from './SortRuleToolbar.module.css';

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
  const fileInputRef = useRef<HTMLInputElement>(null);

  const handleXmlFileSelected = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    onSelectXmlFile(file);
  };

  return (
    <div className={styles.toolbar}>
      {currentFolder && testState.hasTestResult && (
        <div className={styles.testPanel}>
          {testState.phase === 'loading-uids' && (
            <div className={styles.testMessageRow}>
              <span className={styles.testMessage}>
                ⏳ 対象のメール一覧を取得中...
              </span>
              <div className={styles.testActions}>
                <button
                  type="button"
                  className={`btn btn-secondary ${styles.testActionButton}`}
                  onClick={testState.abortTest}
                >
                  中止
                </button>
                {testState.rulesDirtySinceTest && (
                  <button
                    type="button"
                    className={`btn btn-primary ${styles.testActionButton}`}
                    onClick={onRunTest}
                  >
                    再テスト
                  </button>
                )}
                <button
                  type="button"
                  className={`btn btn-secondary ${styles.testActionButton}`}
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
              <div className={styles.testSummaryRow}>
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
                <div className={styles.testActions}>
                  <span className={styles.cacheStats}>
                    キャッシュ: {testState.cachedCount.toLocaleString()} / 新規: {testState.fetchedCount.toLocaleString()}
                  </span>
                  {testState.isRunning && (
                    <button
                      type="button"
                      className={`btn btn-secondary ${styles.testSummaryButton}`}
                      onClick={testState.abortTest}
                    >
                      中止
                    </button>
                  )}
                  {(!testState.isRunning || testState.rulesDirtySinceTest) && (
                    <button
                      type="button"
                      className={`btn ${testState.rulesDirtySinceTest ? 'btn-primary' : 'btn-secondary'} ${styles.testSummaryButton}`}
                      onClick={onRunTest}
                    >
                      再テスト
                    </button>
                  )}
                  <button
                    type="button"
                    className={`btn btn-secondary ${styles.testSummaryButton}`}
                    onClick={onCloseTestPanel}
                  >
                    閉じる
                  </button>
                </div>
              </div>
              <div className={styles.progressTrack}>
                <div
                  className={styles.progressBar}
                  style={{ width: `${testState.phase === 'completed' ? 100 : testState.progressPercent}%` }}
                />
              </div>
            </>
          )}

          {testState.phase === 'error' && (
            <div className={styles.testMessageRow}>
              <span className={styles.testError}>
                ⚠️ {testState.errorMsg}
              </span>
              <div className={styles.testActions}>
                <button
                  type="button"
                  className={`btn btn-secondary ${styles.testActionButton}`}
                  onClick={onRunTest}
                >
                  再テスト
                </button>
                <button
                  type="button"
                  className={`btn btn-secondary ${styles.testActionButton}`}
                  onClick={onCloseTestPanel}
                >
                  閉じる
                </button>
              </div>
            </div>
          )}
        </div>
      )}

      <div className={styles.controls}>
        <div className={styles.primaryControls}>
          {testState.hasTestResult ? (
            <>
              <button
                type="button"
                className={`btn ${activeTab === 'rules' ? 'btn-primary' : 'btn-secondary'} ${styles.tabButton}`}
                onClick={() => setActiveTab('rules')}
              >
                テスト結果 ({matchedRuleCount})
              </button>
              <button
                type="button"
                className={`btn ${activeTab === 'domains' ? 'btn-primary' : 'btn-secondary'} ${styles.tabButton}`}
                onClick={() => setActiveTab('domains')}
              >
                差出人候補 ({testState.sortedDomains.length})
              </button>
            </>
          ) : (
            currentFolder && (
              <button
                type="button"
                className={`btn btn-test ${styles.testButton}`}
                disabled={saving || importing || loading}
                title={`「${folderDisp}」で振り分けテスト・候補を取得（メール移動なし）`}
                onClick={onRunTest}
              >
                テスト・候補を取得
              </button>
            )
          )}
        </div>

        {!testState.hasTestResult && (
          <div className={styles.ruleControls}>
            <input
              ref={fileInputRef}
              type="file"
              accept=".xml,text/xml,application/xml"
              hidden
              onChange={handleXmlFileSelected}
            />
            <button
              type="button"
              disabled={rulesCount >= maxRules || importing || saving || exporting}
              onClick={onOpenNewRule}
              className={
                rulesCount >= maxRules
                  ? `${styles.addRuleButton} ${styles.limitReached}`
                  : styles.addRuleButton
              }
            >
              ＋ ルール追加
            </button>
            <Menu
              isOpen={isXmlMenuOpen}
              onOpenChange={setIsXmlMenuOpen}
              align="end"
              className={`action-menu-dropdown ${styles.xmlMenuPopup}`}
              trigger={
                <button
                  type="button"
                  disabled={importing || exporting || saving}
                  aria-label="XMLメニュー"
                  title={importing || exporting ? 'XML処理中...' : 'XMLインポート / エクスポート'}
                  className={styles.xmlMenuButton}
                >
                  <MoreVerticalIcon size={15} />
                </button>
              }
            >
              <MenuItem
                label="XMLインポート..."
                disabled={importing || saving || exporting}
                onClick={() => fileInputRef.current?.click()}
                className={styles.xmlMenuItem}
              />
              <MenuItem
                label="XMLエクスポート"
                disabled={exporting || importing || saving}
                onClick={onExportXml}
                className={styles.xmlMenuItem}
              />
            </Menu>
          </div>
        )}
      </div>

      {testState.rulesDirtySinceTest && (
        <div className={styles.rulesChangedNotice}>
          ルールが変更されました（「再テスト」で最新のテスト結果と候補を更新できます）
        </div>
      )}
    </div>
  );
}
