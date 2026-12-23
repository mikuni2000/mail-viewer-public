'use client';

import React from 'react';
import { MAX_DISPLAY_CANDIDATE_DOMAINS } from '../../hooks/useSortRuleTest';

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
      <div style={{ textAlign: 'center', padding: '24px 0', color: 'var(--text-muted)', fontSize: '0.85rem' }}>
        不一致のメールはありません。
      </div>
    );
  }

  const domainDenom = unmatchedCount > 0 ? unmatchedCount : 1;

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '8px' }}>
      {displayedDomains.map(([domain, count], index) => {
        const ratio = (count / domainDenom) * 100;
        const addedTarget = addedDomains[domain];

        return (
          <div
            key={domain}
            style={{
              padding: '8px 12px',
              borderRadius: '8px',
              border: '1px solid var(--border-color)',
              backgroundColor: 'var(--bg-secondary)',
              display: 'flex',
              flexDirection: 'column',
              gap: '5px',
            }}
          >
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: '8px',
                flexWrap: 'wrap',
              }}
            >
              <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexWrap: 'wrap', flex: '1 1 200px', minWidth: 0 }}>
                <span style={{ fontSize: '0.75rem', color: 'var(--text-muted)', minWidth: '24px' }}>
                  {index + 1}.
                </span>
                <span
                  style={{
                    fontWeight: 700,
                    fontSize: '0.86rem',
                    color: 'var(--text-primary)',
                    wordBreak: 'break-all',
                  }}
                >
                  {domain}
                </span>
                {addedTarget && (
                  <span
                    style={{
                      fontSize: '0.7rem',
                      padding: '1px 6px',
                      borderRadius: '999px',
                      backgroundColor: 'var(--accent-soft)',
                      color: 'var(--accent-text)',
                      border: '1px solid var(--accent-color)',
                      whiteSpace: 'nowrap',
                    }}
                  >
                    追加済 → {addedTarget}
                  </span>
                )}
              </div>
              <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flexShrink: 0, marginLeft: 'auto' }}>
                <span
                  style={{
                    fontSize: '0.82rem',
                    fontWeight: 600,
                    color: 'var(--text-primary)',
                    fontVariantNumeric: 'tabular-nums',
                  }}
                >
                  {count.toLocaleString()}件 ({ratio.toFixed(1)}%)
                </span>
                {domain !== '(不明)' && (
                  <button
                    type="button"
                    className="btn btn-secondary"
                    disabled={isRuleLimitReached}
                    style={{
                      padding: '3px 8px',
                      fontSize: '0.74rem',
                      opacity: isRuleLimitReached ? 0.5 : 1,
                      cursor: isRuleLimitReached ? 'not-allowed' : 'pointer',
                    }}
                    onClick={() => onAddRuleForDomain(domain)}
                  >
                    ルール追加
                  </button>
                )}
              </div>
            </div>
            <div
              style={{
                width: '100%',
                height: '4px',
                borderRadius: '999px',
                backgroundColor: 'var(--bg-subtle)',
                overflow: 'hidden',
              }}
            >
              <div
                style={{
                  width: `${Math.max(2, Math.min(100, ratio))}%`,
                  height: '100%',
                  backgroundColor: 'var(--accent-color, #2563eb)',
                }}
              />
            </div>
          </div>
        );
      })}
      {omittedDomainCount > 0 && (
        <div
          style={{
            textAlign: 'center',
            padding: '6px 0',
            fontSize: '0.76rem',
            color: 'var(--text-muted)',
          }}
        >
          他 {omittedDomainCount.toLocaleString()} ドメインは省略されています（上位 {MAX_DISPLAY_CANDIDATE_DOMAINS} 件のみ表示）
        </div>
      )}
    </div>
  );
}
