'use client';

import React from 'react';
import { AiAnalysisSummary } from '../../types/mail';

export interface AiScoreBadgesProps {
  summary: AiAnalysisSummary;
  compact?: boolean;
}

export interface AiScoreColors {
  solid: string;
  color: string;
  bg: string;
  border: string;
}

export function getPhishingScoreColors(score: number): AiScoreColors {
  if (score <= 20) {
    return {
      solid: '#16a34a',
      color: '#15803d',
      bg: 'rgba(22, 163, 74, 0.12)',
      border: 'rgba(22, 163, 74, 0.35)',
    };
  }
  if (score <= 60) {
    return {
      solid: '#d97706',
      color: '#b45309',
      bg: 'rgba(217, 119, 6, 0.14)',
      border: 'rgba(217, 119, 6, 0.4)',
    };
  }
  return {
    solid: '#dc2626',
    color: '#b91c1c',
    bg: 'rgba(220, 38, 38, 0.12)',
    border: 'rgba(220, 38, 38, 0.4)',
  };
}

export function getQualityScoreColors(score: number): AiScoreColors {
  if (score >= 80) {
    return {
      solid: '#16a34a',
      color: '#15803d',
      bg: 'rgba(22, 163, 74, 0.12)',
      border: 'rgba(22, 163, 74, 0.35)',
    };
  }
  if (score >= 50) {
    return {
      solid: '#2563eb',
      color: '#1d4ed8',
      bg: 'rgba(37, 99, 235, 0.12)',
      border: 'rgba(37, 99, 235, 0.35)',
    };
  }
  return {
    solid: '#dc2626',
    color: '#b91c1c',
    bg: 'rgba(220, 38, 38, 0.12)',
    border: 'rgba(220, 38, 38, 0.4)',
  };
}

/**
 * 診断済みメールのフィッシング危険度・配信品質スコアをバッジ表示する共通コンポーネント。
 */
export function AiScoreBadges({ summary, compact = false }: AiScoreBadgesProps) {
  const safetyScore = Math.min(100, Math.max(0, 100 - summary.phishingScore));
  const phishingStyle = getPhishingScoreColors(summary.phishingScore);
  const qualityStyle = getQualityScoreColors(summary.qualityScore);

  const baseStyle: React.CSSProperties = {
    display: 'inline-flex',
    alignItems: 'center',
    height: compact ? '18px' : '22px',
    boxSizing: 'border-box',
    padding: compact ? '0 5px' : '0 7px',
    borderRadius: '4px',
    fontSize: compact ? '0.68rem' : '0.72rem',
    fontWeight: 600,
    lineHeight: 1,
    whiteSpace: 'nowrap',
    flexShrink: 0,
  };

  return (
    <span
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        gap: '4px',
        flexShrink: 0,
      }}
    >
      <span
        style={{
          ...baseStyle,
          color: phishingStyle.color,
          backgroundColor: phishingStyle.bg,
          border: `1px solid ${phishingStyle.border}`,
        }}
        title={`AI フィッシング安全度: ${safetyScore}/100 (${summary.phishingRank})`}
      >
        {compact
          ? `安全度 ${safetyScore}`
          : `安全度 ${safetyScore} (${summary.phishingRank})`}
      </span>
      <span
        style={{
          ...baseStyle,
          color: qualityStyle.color,
          backgroundColor: qualityStyle.bg,
          border: `1px solid ${qualityStyle.border}`,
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

  const trackStyle: React.CSSProperties = {
    width: '38px',
    height: '4px',
    borderRadius: '999px',
    backgroundColor: 'rgba(148, 163, 184, 0.28)',
    overflow: 'hidden',
  };

  return (
    <span
      style={{
        display: 'inline-flex',
        flexDirection: 'column',
        justifyContent: 'center',
        gap: '3px',
        flexShrink: 0,
        marginRight: '2px',
      }}
      title={`AI 安全度: ${safetyScore}/100 (${summary.phishingRank}) / 配信品質: ${summary.qualityScore}/100 (${summary.qualityRank})`}
      aria-label={`AI 安全度 ${safetyScore}、品質 ${summary.qualityScore}`}
    >
      <span style={trackStyle}>
        <span
          style={{
            display: 'block',
            width: `${safetyPct}%`,
            height: '100%',
            borderRadius: '999px',
            backgroundColor: safetyColor,
          }}
        />
      </span>
      <span style={trackStyle}>
        <span
          style={{
            display: 'block',
            width: `${qualityPct}%`,
            height: '100%',
            borderRadius: '999px',
            backgroundColor: qualityColor,
          }}
        />
      </span>
    </span>
  );
}
