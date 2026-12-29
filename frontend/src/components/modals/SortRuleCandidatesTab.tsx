import React from 'react';
import { MAX_DISPLAY_CANDIDATE_DOMAINS } from '../../hooks/useSortRuleTest';
import styles from './SortRuleCandidatesTab.module.css';

export interface SortRuleCandidatesTabProps {
  isRunning: boolean;
  unmatchedCount: number;
  displayedDomains: [string, number][];
  omittedDomainCount: number;
  isRuleLimitReached: boolean;
  addedDomains: Record<string, string>;
  onAddRuleForDomain: (domain: string) => void;
}

export function SortRuleCandidatesTab({
  isRunning,
  unmatchedCount,
  displayedDomains,
  omittedDomainCount,
  isRuleLimitReached,
  addedDomains,
  onAddRuleForDomain,
}: SortRuleCandidatesTabProps) {

  if (displayedDomains.length === 0 && !isRunning) {
    return (
      <div className={styles.empty}>
        不一致のメールはありません。
      </div>
    );
  }

  const domainDenom = unmatchedCount > 0 ? unmatchedCount : 1;

  return (
    <div className={styles.list}>
      {displayedDomains.map(([domain, count], index) => {
        const ratio = (count / domainDenom) * 100;
        const addedTarget = addedDomains[domain];

        return (
          <div
            key={domain}
            className={styles.card}
          >
            <div className={styles.cardHeader}>
              <div className={styles.domainInfo}>
                <span className={styles.rank}>
                  {index + 1}.
                </span>
                <span className={styles.domain}>
                  {domain}
                </span>
                {addedTarget && (
                  <span className={styles.addedBadge}>
                    追加済 → {addedTarget}
                  </span>
                )}
              </div>
              <div className={styles.actions}>
                <span className={styles.count}>
                  {count.toLocaleString()}件 ({ratio.toFixed(1)}%)
                </span>
                {domain !== '(不明)' && (
                  <button
                    type="button"
                    className={`btn btn-secondary ${styles.addButton}`}
                    disabled={isRuleLimitReached}
                    onClick={() => onAddRuleForDomain(domain)}
                  >
                    ルール追加
                  </button>
                )}
              </div>
            </div>
            <div className={styles.ratioTrack}>
              <div
                className={styles.ratioBar}
                style={{ width: `${Math.max(2, Math.min(100, ratio))}%` }}
              />
            </div>
          </div>
        );
      })}
      {omittedDomainCount > 0 && (
        <div className={styles.omitted}>
          他 {omittedDomainCount.toLocaleString()} ドメインは省略されています（上位 {MAX_DISPLAY_CANDIDATE_DOMAINS} 件のみ表示）
        </div>
      )}
    </div>
  );
}
