import { ComposeMode, MailDetail } from '../types/mail';
import { extractEmailAddress } from './mailFormatters';

export { extractEmailAddress };

export interface ComposeInitialData {
  mode: ComposeMode;
  to: string[];
  cc: string[];
  bcc: string[];
  subject: string;
  textBody: string;
  inReplyTo?: string | null;
  references?: string | null;
  draftUid?: number | null;
  draftFolder?: string | null;
}

const EMAIL_SIMPLE_REGEX = /^[^\s@<>]+@[^\s@<>]+\.[^\s@<>]+$/;

/**
 * メールアドレス入力文字列の簡易バリデーションを行います。
 */
export function isValidEmailInput(raw: string): boolean {
  const addr = extractEmailAddress(raw);
  return EMAIL_SIMPLE_REGEX.test(addr);
}

/**
 * カンマ区切りの宛先ヘッダー文字列を個別アドレス配列に分割します。
 * ダブルクォート内のカンマは分割しないように考慮します。
 */
export function splitAddressHeader(header?: string | null): string[] {
  if (!header || !header.trim() || header.trim() === '(不明)') return [];
  const result: string[] = [];
  let current = '';
  let inQuotes = false;
  for (let i = 0; i < header.length; i++) {
    const ch = header[i];
    if (ch === '"') {
      inQuotes = !inQuotes;
      current += ch;
    } else if (ch === ',' && !inQuotes) {
      const trimmed = current.trim();
      if (trimmed) result.push(trimmed);
      current = '';
    } else {
      current += ch;
    }
  }
  const last = current.trim();
  if (last) result.push(last);
  return result;
}

function prefixSubject(subject: string | undefined | null, prefix: 'Re:' | 'Fwd:'): string {
  const clean = (subject || '').trim();
  if (!clean) return `${prefix} `;
  const pattern = prefix === 'Re:' ? /^re:\s*/i : /^(fwd|fw):\s*/i;
  return pattern.test(clean) ? clean : `${prefix} ${clean}`;
}

function buildQuotedText(detail: MailDetail): string {
  const plain = (detail.textBody || '').trim();
  const lines = plain ? plain.split(/\r?\n/) : [];
  return lines.map((line) => `> ${line}`).join('\n');
}

function buildReferencesHeader(detail: MailDetail): string | null {
  const msgId = detail.messageId?.trim();
  const refs = detail.references?.trim();
  if (refs && msgId) {
    return refs.includes(msgId) ? refs : `${refs} ${msgId}`;
  }
  return msgId || refs || null;
}

/**
 * 既存のメール詳細から返信・全員返信・転送・下書き編集用の初期データを生成します。
 */
export function buildComposeInitialData(
  mode: ComposeMode,
  detail?: MailDetail | null,
  currentUserEmail?: string | null
): ComposeInitialData {
  if (!detail || mode === 'new') {
    return {
      mode: 'new',
      to: [],
      cc: [],
      bcc: [],
      subject: '',
      textBody: '',
    };
  }

  if (mode === 'draft') {
    return {
      mode: 'draft',
      to: splitAddressHeader(detail.to),
      cc: splitAddressHeader(detail.cc),
      bcc: splitAddressHeader(detail.bcc),
      subject: detail.subject || '',
      textBody: detail.textBody || '',
      draftUid: detail.uid,
      draftFolder: detail.folder,
    };
  }

  const senderRaw =
    detail.replyTo && detail.replyTo.trim() && detail.replyTo !== '(不明)'
      ? detail.replyTo.trim()
      : detail.fromHeader?.address || detail.from || '';

  const senderList = splitAddressHeader(senderRaw);
  const dateLabel = detail.sentDate || detail.internalDate || '';
  const fromLabel = detail.fromHeader?.raw || detail.from || '';
  const quoted = buildQuotedText(detail);

  if (mode === 'reply') {
    const body = `\n\n${dateLabel} ${fromLabel} のメッセージ:\n${quoted}`;
    return {
      mode: 'reply',
      to: senderList,
      cc: [],
      bcc: [],
      subject: prefixSubject(detail.subject, 'Re:'),
      textBody: body,
      inReplyTo: detail.messageId || null,
      references: buildReferencesHeader(detail),
    };
  }

  if (mode === 'replyAll') {
    const myEmailLower = extractEmailAddress(currentUserEmail || '').toLowerCase();
    const seenAddrs = new Set<string>(
      senderList.map((a) => extractEmailAddress(a).toLowerCase())
    );
    const ccCandidates = [
      ...splitAddressHeader(detail.to),
      ...splitAddressHeader(detail.cc),
    ].filter((raw) => {
      const lower = extractEmailAddress(raw).toLowerCase();
      if (!lower || lower === myEmailLower || seenAddrs.has(lower)) {
        return false;
      }
      seenAddrs.add(lower);
      return true;
    });

    const body = `\n\n${dateLabel} ${fromLabel} のメッセージ:\n${quoted}`;
    return {
      mode: 'replyAll',
      to: senderList,
      cc: ccCandidates,
      bcc: [],
      subject: prefixSubject(detail.subject, 'Re:'),
      textBody: body,
      inReplyTo: detail.messageId || null,
      references: buildReferencesHeader(detail),
    };
  }

  // forward
  const forwardHeader = [
    '---------- Forwarded message ---------',
    `From: ${fromLabel}`,
    `Date: ${dateLabel}`,
    `Subject: ${detail.subject || ''}`,
    `To: ${detail.to || ''}`,
  ].join('\n');
  const forwardBody = `\n\n${forwardHeader}\n\n${detail.textBody || ''}`;

  return {
    mode: 'forward',
    to: [],
    cc: [],
    bcc: [],
    subject: prefixSubject(detail.subject, 'Fwd:'),
    textBody: forwardBody,
  };
}
