import type { DomainAuth, DomainInfo, FolderRole, FromHeader } from '../types/mail';
import { isBeforeDmarcSupport, isArchiveFolder } from '../types/mail';
import { toAsciiDomain } from './domainUtils';

const EMAIL_AVATAR_PALETTE: Array<{ backgroundColor: string; color: string }> = [
  { backgroundColor: 'rgba(59, 130, 246, 0.08)', color: '#3b76d8' },  // blue
  { backgroundColor: 'rgba(14, 165, 233, 0.08)', color: '#2884b8' },  // sky
  { backgroundColor: 'rgba(20, 184, 166, 0.08)', color: '#1d8f82' },  // teal
  { backgroundColor: 'rgba(16, 185, 129, 0.08)', color: '#248f6b' },  // emerald
  { backgroundColor: 'rgba(34, 197, 94, 0.08)', color: '#2f8a52' },   // green
  { backgroundColor: 'rgba(132, 204, 22, 0.09)', color: '#658c22' },  // olive
  { backgroundColor: 'rgba(217, 119, 6, 0.08)', color: '#b06a20' },   // amber
  { backgroundColor: 'rgba(234, 88, 12, 0.08)', color: '#b85a2e' },   // terracotta
  { backgroundColor: 'rgba(225, 29, 72, 0.08)', color: '#b8445e' },   // rose
  { backgroundColor: 'rgba(219, 39, 119, 0.08)', color: '#b34778' },  // pink
  { backgroundColor: 'rgba(168, 85, 247, 0.08)', color: '#8a54bd' },  // plum
  { backgroundColor: 'rgba(99, 102, 241, 0.08)', color: '#5c60c4' },  // indigo
  { backgroundColor: 'rgba(100, 116, 139, 0.09)', color: '#64748b' }, // slate
];

/**
 * "表示名 <user@example.com>" または "user@example.com" からメールアドレス部分を抽出します。
 */
export function extractEmailAddress(raw: string): string {
  const trimmed = raw.trim();
  const match = trimmed.match(/<([^<>]+)>/);
  return (match ? match[1] : trimmed).trim();
}

export type SenderAvatarKind = 'shop' | 'news' | 'support' | 'notify' | 'person';

const AVATAR_KIND_RULES: Array<{
  kind: Exclude<SenderAvatarKind, 'person'>;
  localPattern: RegExp;
  localSuffixPattern?: RegExp;
  domainPattern?: RegExp;
}> = [
  {
    kind: 'shop',
    localPattern: /(?:^|[-_.])(order|shop|store|cart|buy|checkout|billing|invoice|payment|pay|receipt|purchase|ec|ticket|reserve|booking)(?:$|[-_.0-9])/i,
    localSuffixPattern: /(shop|store|cart|billing|invoice|payment|receipt|purchase|ticket|reserve|booking)(?:$|[-_.0-9])/i,
  },
  {
    kind: 'news',
    localPattern: /(?:^|[-_.])(news|newsletter|magazine|mailmag|campaign|promo|marketing|offer|digest|announce|event|media|editorial)(?:$|[-_.0-9])/i,
    localSuffixPattern: /(news|newsletter|magazine|mailmag|campaign|digest|announce)(?:$|[-_.0-9])/i,
    domainPattern: /^(news|newsletter|mailmag|magazine)\./i,
  },
  {
    kind: 'support',
    localPattern: /(?:^|[-_.])(support|help|info|information|contact|inquiry|service|customer|cs|desk|admin|staff|office|sales|recruit|hr|team)(?:$|[-_.0-9])/i,
    localSuffixPattern: /(support|info|information|contact|inquiry|service|customer|desk)(?:$|[-_.0-9])/i,
  },
  {
    kind: 'notify',
    localPattern: /(?:^|[-_.])(noreply|no-reply|no_reply|donotreply|do-not-reply|notify|notification|notifications|notice|alert|alerts|system|auto|mailer|bounce|postmaster|daemon|security|verify|auth|account|confirm|update)(?:$|[-_.0-9])/i,
    localSuffixPattern: /(noreply|no-reply|no_reply|donotreply|do-not-reply|notify|notification|notifications|notice|alert|alerts|mailer)(?:$|[-_.0-9])/i,
  },
];

/**
 * メールアドレスのローカル部・ドメインから差出人アイコンのシルエット種別を判定する
 */
export function getSenderAvatarKind(rawAddress?: string | null): SenderAvatarKind {
  if (!rawAddress) return 'person';
  const email = extractEmailAddress(rawAddress).toLowerCase();
  const atIdx = email.indexOf('@');
  if (atIdx < 0) return 'person';
  const localPart = email.slice(0, atIdx);
  const domain = email.slice(atIdx + 1);
  for (const rule of AVATAR_KIND_RULES) {
    if (
      rule.localPattern.test(localPart) ||
      (rule.localSuffixPattern && rule.localSuffixPattern.test(localPart)) ||
      (rule.domainPattern && rule.domainPattern.test(domain))
    ) {
      return rule.kind;
    }
  }
  return 'person';
}

/**
 * メールアドレスのハッシュ値から決定論的なアバター配色を返す
 */
export function getEmailAvatarColors(
  rawAddress?: string | null
): { backgroundColor: string; color: string } | undefined {
  if (!rawAddress) return undefined;
  const email = extractEmailAddress(rawAddress).toLowerCase();
  if (!email) return undefined;
  let hash = 2166136261;
  for (let i = 0; i < email.length; i++) {
    hash ^= email.charCodeAt(i);
    hash = Math.imul(hash, 16777619);
  }
  const index = (hash >>> 0) % EMAIL_AVATAR_PALETTE.length;
  return EMAIL_AVATAR_PALETTE[index];
}

export function formatDomainAge(days?: number | null): string {
  if (days === undefined || days === null) return '';
  if (days < 30) return `約${days}日前`;
  if (days < 365) return `約${Math.floor(days / 30)}ヶ月前`;
  const years = Math.floor(days / 365);
  return `約${years}年前`;
}

/**
 * ドメイン登録日の日付文字列を他と同様に「yyyy/MM/dd」形式（/区切り）に変換する
 */
export function formatRegistrationDate(dateStr?: string | null): string {
  if (!dateStr) return '';
  return dateStr.substring(0, 10).replace(/-/g, '/');
}

/**
 * ドメイン登録情報をツールチップ (title属性) 用の複数行テキストに整形する
 */
export function formatDomainInfoTooltip(
  info: DomainInfo | null,
  loading: boolean = false,
  includeRegistrableDomain: boolean = false
): string {
  if (loading) return 'ドメイン登録情報: 取得中...';
  if (!info) return '';
  const lines: string[] = [];
  if (includeRegistrableDomain && info.registrableDomain) {
    lines.push(`組織ドメイン (eTLD+1): ${info.registrableDomain}`);
  }
  if (info.registrationDate) {
    const ageText = formatDomainAge(info.domainAgeDays);
    lines.push(
      `ドメイン登録日: ${formatRegistrationDate(info.registrationDate)}${ageText ? `（${ageText}）` : ''}`
    );
    if (info.registrar) {
      lines.push(`レジストラ: ${info.registrar}`);
    }
    if (info.isNewlyRegistered) {
      lines.push('⚠ 新規取得ドメイン（30日以内）');
    }
  } else if (info.error) {
    lines.push(`ドメイン登録情報: ${info.error}`);
  }
  return lines.join('\n');
}

/**
 * 日時文字列から秒（:ss）を省略して「yyyy/MM/dd HH:mm」形式で返す
 */
export function formatMailDate(dateStr?: string | null): string {
  if (!dateStr) return '';
  return dateStr.trim().replace(/^(\d{4}[/-]\d{2}[/-]\d{2}\s+\d{2}:\d{2}):\d{2}$/, '$1');
}

/**
 * メール一覧用の短縮日時フォーマット
 * - 当日: 時刻（H:mm、先頭ゼロなし）
 * - 昨日: 「昨日H:mm」
 * - 今年のその他: 月日（M/D、先頭ゼロなし）
 * - それ以外: 年月日（yyyy/M/D、月日先頭ゼロなし）
 */
export function formatShortListDate(dateStr?: string | null, now: Date = new Date()): string {
  const formatted = formatMailDate(dateStr);
  if (!formatted) return '';
  const match = formatted.match(/^(\d{4})[/-](\d{2})[/-](\d{2})(?:\s+(\d{1,2}):(\d{2}))?/);
  if (!match) return formatted;
  const [, y, m, d, hh, mm] = match;
  const yNum = Number(y);
  const mNum = Number(m);
  const dNum = Number(d);
  const formattedTime = hh !== undefined && mm !== undefined ? `${Number(hh)}:${mm}` : '';

  const isSameDay = (target: Date) =>
    yNum === target.getFullYear() &&
    mNum === target.getMonth() + 1 &&
    dNum === target.getDate();

  if (formattedTime && isSameDay(now)) {
    return formattedTime;
  }

  const yesterday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1);
  if (formattedTime && isSameDay(yesterday)) {
    return `昨日${formattedTime}`;
  }

  if (yNum === now.getFullYear()) {
    return `${mNum}/${dNum}`;
  }

  return `${yNum}/${mNum}/${dNum}`;
}

/**
 * 最終ポーリング日時を「yyyy/MM/dd HH:mm:ss」形式でフォーマットするヘルパー
 */
export function formatLastPolledTime(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  const hh = String(date.getHours()).padStart(2, '0');
  const mm = String(date.getMinutes()).padStart(2, '0');
  const ss = String(date.getSeconds()).padStart(2, '0');
  return `${y}/${m}/${d} ${hh}:${mm}:${ss}`;
}

/**
 * 送信済み・下書き・受信メールに応じた表示日時の算出ヘルパー
 * 受信フォルダーでは受信日時（INTERNALDATE）、送信済み・下書きでは作成日時（Dateヘッダー）を表示
 */
export function getMailDateDisplay(
  isSentOrDraft: boolean,
  sentDate?: string | null,
  receivedDate?: string | null,
  internalDate?: string | null
) {
  const label = isSentOrDraft ? '作成日時:' : '受信日時:';
  const mainDate = isSentOrDraft ? sentDate : (receivedDate || internalDate);
  const formattedMainDate = formatMailDate(mainDate);

  return {
    label,
    mainDate,
    formattedMainDate,
  };
}

export function formatSender(fromStr: string): string {
  if (!fromStr) return '(不明)';
  const trimmed = fromStr.trim();
  const angleMatch = trimmed.match(/^(.+?)\s*<([^>]+)>$/);
  if (angleMatch) {
    let name = angleMatch[1].trim();
    if ((name.startsWith('"') && name.endsWith('"')) || (name.startsWith("'") && name.endsWith("'"))) {
      name = name.slice(1, -1).trim();
    }
    if (name) {
      return name;
    }
    return angleMatch[2].trim();
  }
  const angleOnlyMatch = trimmed.match(/^<([^>]+)>$/);
  if (angleOnlyMatch) {
    return angleOnlyMatch[1].trim();
  }
  return trimmed;
}

/**
 * ツールチップ用: メールアドレスも含めたフルの差出人を返却
 */
export function formatFullSender(mail: { from: string; fromHeader?: FromHeader | null }): string {
  if (mail.fromHeader?.raw) return mail.fromHeader.raw;
  if (mail.fromHeader?.name && mail.fromHeader?.address) {
    if (mail.fromHeader.name === mail.fromHeader.address) {
      return mail.fromHeader.address;
    }
    return `${mail.fromHeader.name} <${mail.fromHeader.address}>`;
  }
  if (mail.fromHeader?.address) return mail.fromHeader.address;
  return mail.from || '(不明)';
}

/**
 * 送信済み・下書き一覧用: 宛先文字列（カンマ区切り複数対応）を表示名中心に整形して返却
 */
export function formatRecipient(toStr?: string | null): string {
  if (!toStr || !toStr.trim() || toStr.trim() === '(不明)') return '(未指定)';
  return toStr
    .split(',')
    .map((part) => formatSender(part.trim()))
    .filter(Boolean)
    .join(', ') || '(未指定)';
}

/**
 * 送信済み・下書き一覧のツールチップ用: メールアドレスも含めたフルの宛先を返却
 */
export function formatFullRecipient(toStr?: string | null): string {
  if (!toStr || !toStr.trim() || toStr.trim() === '(不明)') return '(未指定)';
  return toStr.trim();
}

export function formatFolderDisplayName(fullName: string, role?: FolderRole): string {
  if (role === 'INBOX' || fullName.toUpperCase() === 'INBOX') return '受信箱';
  if (role === 'ARCHIVE' || isArchiveFolder(fullName, role)) return fullName;
  if (role === 'SENT') return '送信済み';
  if (role === 'DRAFTS') return '下書き';
  if (role === 'JUNK') return '迷惑メール';
  if (role === 'TRASH') return 'ごみ箱';
  return fullName;
}

export function getFolderIcon(fullName: string, role?: FolderRole): string {
  if (role === 'INBOX' || fullName.toUpperCase() === 'INBOX') return '📥';
  if (role === 'ARCHIVE' || isArchiveFolder(fullName, role)) return '🗄️';
  if (role === 'SENT') return '📤';
  if (role === 'DRAFTS') return '📝';
  if (role === 'JUNK') return '⚠️';
  if (role === 'TRASH') return '🗑️';
  return '📁';
}

export function formatFolderLabel(
  fullName: string,
  messageCount?: number | null,
  unreadCount?: number | null,
  role?: FolderRole
): string {
  const baseLabel = formatFolderDisplayName(fullName, role);
  let countSuffix = '';
  if (messageCount !== undefined && messageCount !== null) {
    if (unreadCount !== undefined && unreadCount !== null && unreadCount > 0) {
      countSuffix = ` (${unreadCount} / ${messageCount})`;
    } else {
      countSuffix = ` (${messageCount})`;
    }
  }
  // ドロップダウンリストの右端が詰まらないよう余白（ノーブレークスペース）を付与
  return `${baseLabel}${countSuffix}\u00A0\u00A0\u00A0`;
}

export function getAuthBgClass(status?: string | null, dateStr?: string | null): string {
  const s = status ? status.toLowerCase() : '';
  if (s === 'pass') return '';
  if (s === 'fail' || s === 'softfail') return 'auth-bg-fail';

  // 受信側メールサーバーの DMARC 検証対応日以前のメールで未検出/未設定の場合は警告しない
  if (isBeforeDmarcSupport(dateStr) && (!status || s === 'none')) {
    return '';
  }
  return 'auth-bg-warning';
}

export function getAuthIcon(status?: string | null, dateStr?: string | null): string {
  const s = status ? status.toLowerCase() : '';
  if (s === 'pass') return '🛡️';
  if (s === 'fail' || s === 'softfail') return '🚨';

  // 受信側メールサーバーの DMARC 検証対応日以前のメールで未検出/未設定の場合は通常アイコン
  if (isBeforeDmarcSupport(dateStr) && (!status || s === 'none')) {
    return '👤';
  }
  return '⚠️';
}

export function getAvatarAuthClass(status?: string | null, dateStr?: string | null): string {
  const s = status ? status.toLowerCase() : '';
  if (s === 'pass') return 'avatar-default';
  if (s === 'fail' || s === 'softfail') return 'avatar-fail';

  // 受信側メールサーバーの DMARC 検証対応日以前のメールで未検出/未設定の場合は通常アバター
  if (isBeforeDmarcSupport(dateStr) && (!status || s === 'none')) {
    return 'avatar-default';
  }
  return 'avatar-warning';
}

export function getChipClass(status?: string | null, dateStr?: string | null): string {
  const s = status ? status.toLowerCase() : '';
  if (s === 'pass') return 'chip-pass';
  if (s === 'fail' || s === 'softfail') return 'chip-fail';

  // 受信側メールサーバーの DMARC 検証対応日以前のメールで未検出/未設定の場合はグレー表示
  if (isBeforeDmarcSupport(dateStr) && (!status || s === 'none')) {
    return 'chip-none';
  }
  return 'chip-warning';
}

/**
 * ドメイン認証バッジ内の表示テキストを返却
 * pass: pass（ドメイン名）
 * pass以外: status（結果）説明
 */
export function getDomainAuthBadgeText(
  status?: string | null,
  rawDomain?: string | null,
  dateStr?: string | null
): string {
  const s = status ? status.toLowerCase().trim() : '';
  if (!s) {
    return isBeforeDmarcSupport(dateStr) ? '未検証' : '未検出';
  }
  const domain = toAsciiDomain(rawDomain || '未検出');
  switch (s) {
    case 'pass':
      return `✓ ${domain}`;
    case 'fail':
      return '送信元なりすましの可能性';
    case 'softfail':
      return '送信元が疑わしいメール';
    case 'none':
      return 'DMARC未導入';
    case 'neutral':
      return '判定保留';
    case 'temperror':
      return '一時エラー';
    case 'permerror':
      return '設定エラー';
    case 'policy':
      return 'ポリシー制限';
    case 'nxdomain':
      return 'ドメイン不在';
    default:
      return `${s}エラー`;
  }
}

/**
 * DMARC検証結果（PASS以外）の日本語説明テキストを返却
 */
export function getDmarcStatusExplanation(status?: string | null, dateStr?: string | null): string {
  if (!status) {
    return isBeforeDmarcSupport(dateStr)
      ? '対応前（未検証）'
      : '未検出（認証ヘッダーなし）';
  }
  const s = status.toLowerCase();
  switch (s) {
    case 'permerror':
      return '設定エラー（構文エラー・複数レコード等）';
    case 'temperror':
      return '一時エラー（DNS照会タイムアウト等）';
    case 'fail':
      return '認証失敗（送信元なりすましの可能性）';
    case 'softfail':
      return '認証不完全（送信元が疑わしいメール）';
    case 'none':
      return 'ポリシー未設定（DMARC未導入）';
    case 'neutral':
      return '判定保留（正否宣言なし）';
    case 'policy':
      return 'ポリシー制限により不合格';
    case 'nxdomain':
      return 'ドメインが存在しません';
    case 'pass':
      return '正当な送信元ドメインとして認証合格';
    default:
      return `${status.toUpperCase()}エラー`;
  }
}

export function formatPeriodRange(sinceVal: string, offset: number): string {
  if (sinceVal === 'all') return '全期間';
  const now = new Date();
  const months = sinceVal === '1m' ? 1 : sinceVal === '6m' ? 6 : sinceVal === '1y' ? 12 : 3;

  const dEnd = new Date(now.getFullYear(), now.getMonth() - months * offset, now.getDate());
  const dStart = new Date(now.getFullYear(), now.getMonth() - months * (offset + 1), now.getDate());

  const fmt = (d: Date) => `${d.getFullYear()}/${d.getMonth() + 1}/${d.getDate()}`;

  if (offset === 0) {
    return `${fmt(dStart)}〜現在`;
  } else {
    return `${fmt(dStart)}〜${fmt(dEnd)}`;
  }
}

export function buildOptimisticAuthResult(authStatus?: string | null, dmarcDomain?: string | null): DomainAuth {
  const s = authStatus ? authStatus.toUpperCase() : 'NONE';
  const overallStatus: 'PASS' | 'FAIL' | 'WARNING' =
    s === 'PASS' ? 'PASS' : s === 'FAIL' ? 'FAIL' : 'WARNING';
  return {
    authenticated: s === 'PASS',
    overallStatus,
    dmarc: authStatus ? {
      status: authStatus.toLowerCase(),
      domain: dmarcDomain || null,
      details: null,
    } : null,
    spf: null,
    dkim: null,
    bimi: null,
    authServId: null,
    rawHeader: null,
  };
}

export function getUrlFolder(): string | null {
  if (typeof window !== 'undefined') {
    const params = new URLSearchParams(window.location.search);
    const f = params.get('folder');
    if (f && f.trim()) {
      try {
        return decodeURIComponent(f.trim());
      } catch {
        return f.trim();
      }
    }
  }
  return null;
}

/**
 * folder パラメータを含むクエリ文字列を生成（URL エンコードを適用）
 */
export function getFolderQueryString(folder: string): string {
  return `?folder=${encodeURIComponent(folder)}`;
}

/**
 * 指定ベースパスに folder パラメータを安全に付加した URL を生成（URL エンコードを適用）
 */
export function buildFolderUrl(basePath: string, folder: string): string {
  const encoded = encodeURIComponent(folder);
  const separator = basePath.includes('?') ? '&' : '?';
  return `${basePath}${separator}folder=${encoded}`;
}

/**
 * ファイルサイズを人間が読みやすい形式 (B, KB, MB, GB) にフォーマット
 */
export function formatFileSize(bytes?: number | null): string {
  if (bytes === undefined || bytes === null || bytes < 0) return '';
  if (bytes === 0) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB'];
  const i = Math.floor(Math.log(bytes) / Math.log(k));
  const val = bytes / Math.pow(k, i);
  return `${val < 10 && i > 0 ? val.toFixed(1) : Math.round(val)} ${sizes[i]}`;
}

/**
 * メール件名からOSで安全な .eml ファイル名を生成する
 */
export function sanitizeEmlFilename(subject?: string | null): string {
  const cleaned = (subject ?? '')
    .replace(/[\u0000-\u001F\u007F\\/:*?"<>|]/g, '_')
    .trim()
    .replace(/[. ]+$/, '');
  const truncated =
    cleaned.length > 120 ? cleaned.slice(0, 120).replace(/[. ]+$/, '') : cleaned;
  const base = truncated.length > 0 ? truncated : 'mail';
  return `${base}.eml`;
}

/**
 * メールを .eml 形式でダウンロードする
 */
export function downloadMailAsEml(
  uid: number,
  folder: string,
  subject?: string | null
): void {
  const filename = sanitizeEmlFilename(subject);
  const url = `/api/messages/${uid}/eml?folder=${encodeURIComponent(folder)}`;
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
}

