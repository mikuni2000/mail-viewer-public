import React from 'react';

type TextToken =
  | { type: 'text'; value: string }
  | { type: 'link'; href: string; label: string };

const BARE_LINK_REGEX =
  /(https?:\/\/[^\s"'<>\u3000]+)|([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,})/g;

/**
 * プレーンテキストを通常テキスト・URLリンク・メールアドレスリンクのトークン列に分解する
 */
function tokenizeTextLinks(text: string): TextToken[] {
  const tokens: TextToken[] = [];
  let lastIndex = 0;
  let match: RegExpExecArray | null;
  BARE_LINK_REGEX.lastIndex = 0;

  while ((match = BARE_LINK_REGEX.exec(text)) !== null) {
    const startIndex = match.index;
    const rawUrl = match[1];
    const rawEmail = match[2];

    if (startIndex > lastIndex) {
      tokens.push({ type: 'text', value: text.substring(lastIndex, startIndex) });
    }

    if (rawUrl) {
      let url = rawUrl;
      let trailing = '';
      const trailingMatch = url.match(/([.,!?:;。、）］」』]+)$/);
      if (trailingMatch) {
        trailing = trailingMatch[1];
        url = url.slice(0, -trailing.length);
      }
      if (url) {
        tokens.push({ type: 'link', href: url, label: url });
      }
      if (trailing) {
        tokens.push({ type: 'text', value: trailing });
      }
    } else if (rawEmail) {
      let email = rawEmail;
      let trailing = '';
      if (email.endsWith('.')) {
        email = email.slice(0, -1);
        trailing = '.';
      }
      if (email) {
        tokens.push({ type: 'link', href: `mailto:${email}`, label: email });
      }
      if (trailing) {
        tokens.push({ type: 'text', value: trailing });
      }
    }

    lastIndex = startIndex + match[0].length;
  }

  if (lastIndex < text.length) {
    tokens.push({ type: 'text', value: text.substring(lastIndex) });
  }

  return tokens;
}

/**
 * プレーンテキスト中の URL・メールアドレスを検出し、
 * クリック時に確認モーダルを開く <a> タグに変換して React ノードとして返却する
 */
export function renderTextWithLinks(
  text?: string | null,
  onOpenExternalLink?: (url: string) => void
): React.ReactNode {
  if (!text || text.trim() === '') {
    return '(本文がありません)';
  }

  return tokenizeTextLinks(text).map((token, idx) => {
    if (token.type === 'text') {
      return token.value;
    }
    const targetHref = token.href;
    return (
      <a
        key={`link-${idx}`}
        href={targetHref}
        target="_blank"
        rel="noopener noreferrer"
        className="body-text-link"
        onClick={(e) => {
          e.preventDefault();
          onOpenExternalLink?.(targetHref);
        }}
        onAuxClick={(e) => {
          if (e.button === 1) {
            e.preventDefault();
            onOpenExternalLink?.(targetHref);
          }
        }}
      >
        {token.label}
      </a>
    );
  });
}

function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

/**
 * プレーンテキストを安全にHTMLエスケープしつつ、URL・メールアドレスを
 * <a> タグに変換した HTML 文字列として返却する（iframe 内描画用）
 */
export function renderTextAsHtml(text?: string | null): string {
  if (!text || text.trim() === '') {
    return '(本文がありません)';
  }

  return tokenizeTextLinks(text)
    .map((token) => {
      if (token.type === 'text') {
        return escapeHtml(token.value);
      }
      const escapedHref = escapeHtml(token.href);
      const escapedLabel = escapeHtml(token.label);
      return `<a href="${escapedHref}" target="_blank" rel="noopener noreferrer">${escapedLabel}</a>`;
    })
    .join('');
}
