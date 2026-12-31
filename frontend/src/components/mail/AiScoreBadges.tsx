import React from 'react';
import { AiAnalysisSummary } from '../../types/mail';
import { getPhishingScoreColors, getQualityScoreColors } from '../../utils/aiScoreColors';
import styles from './AiScoreBadges.module.css';

export interface AiScoreBadgesProps {
  summary: AiAnalysisSummary;
  compact?: boolean;
}

/**
 * 診断済みメールのフィッシング危険度・配信品質スコアをバッジ表示する共通コンポーネント。
 */
export function AiScoreBadges({ summary, compact = false }: AiScoreBadgesProps) {
  const safetyScore = Math.min(100, Math.max(0, 100 - summary.phishingScore));
  const phishingStyle = getPhishingScoreColors(summary.phishingScore);
  const qualityStyle = getQualityScoreColors(summary.qualityScore);

  const badgeClass = `${styles.badge} ${compact ? styles.compact : ''}`;

  return (
    <span className={styles.badges}>
      <span
        className={badgeClass}
        style={{
          color: phishingStyle.color,
          backgroundColor: phishingStyle.bg,
          borderColor: phishingStyle.border,
        }}
        title={`AI フィッシング安全度: ${safetyScore}/100 (${summary.phishingRank})`}
      >
        {compact
          ? `安全度 ${safetyScore}`
          : `安全度 ${safetyScore} (${summary.phishingRank})`}
      </span>
      <span
        className={badgeClass}
        style={{
          color: qualityStyle.color,
          backgroundColor: qualityStyle.bg,
          borderColor: qualityStyle.border,
        }}
        title={`AI 配信品質スコア: ${summary.qualityScore}/100 (${summary.qualityRank})`}
      >
        {compact
          ? `品質 ${summary.qualityScore}`
          : `品質 ${summary.qualityScore} (${summary.qualityRank})`}
      </span>
    </span>
  );
}

/**
 * メール一覧用：安全性（100 - 危険度：上）と配信品質（下）を2本のミニバーで縦に並べて表示するコンポーネント。
 * 両方とも「長い・緑＝良い、短い・赤＝要注意」の向きで統一しています。
 */
export function AiScoreBars({ summary }: { summary: AiAnalysisSummary }) {
  const safetyScore = Math.min(100, Math.max(0, 100 - summary.phishingScore));
  const safetyPct = Math.min(100, Math.max(8, safetyScore));
  const qualityPct = Math.min(100, Math.max(8, summary.qualityScore));
  const safetyColor = getPhishingScoreColors(summary.phishingScore).solid;
  const qualityColor = getQualityScoreColors(summary.qualityScore).solid;

  return (
    <span
      className={styles.bars}
      title={`AI 安全度: ${safetyScore}/100 (${summary.phishingRank}) / 配信品質: ${summary.qualityScore}/100 (${summary.qualityRank})`}
      aria-label={`AI 安全度 ${safetyScore}、品質 ${summary.qualityScore}`}
    >
      <span className={styles.track}>
        <span
          className={styles.fill}
          style={{ width: `${safetyPct}%`, backgroundColor: safetyColor }}
        />
      </span>
      <span className={styles.track}>
        <span
          className={styles.fill}
          style={{ width: `${qualityPct}%`, backgroundColor: qualityColor }}
        />
      </span>
    </span>
  );
}
