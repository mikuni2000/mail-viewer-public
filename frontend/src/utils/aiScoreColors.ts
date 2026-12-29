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
