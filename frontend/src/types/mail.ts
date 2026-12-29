// IMAP メールビューア共通型定義
// API の DTO は OpenAPI 生成型 (`src/api/schema.d.ts`) を単一の情報源とし、ここでは別名の定義と UI 向けのヘルパーのみを持つ。
import type { components } from '../api/schema';

type Schemas = components['schemas'];

/**
 * API 仕様上は nullable/optional だが、サーバーが常に値を返す（UI が非 null を前提とする）フィールドを必須化する。
 * 生成型と UI 向け型の差分をここに集約する。
 */
type NonNullFields<T, K extends keyof T> = Omit<T, K> & { [P in K]-?: NonNullable<T[P]> };

export type ServerConfig = NonNullFields<Schemas['ImapServerConfigDto'], 'id' | 'host'>;

export type OAuthProviderInfo = Schemas['OAuthProviderInfoDto'];

export type AppUserInfo = Schemas['AppUserInfoDto'];

export type AccountSession = Schemas['AccountSessionDto'];

export type FolderRole = Schemas['FolderDto']['role'];

export type SearchCondition = 'all' | 'starred' | 'flagged' | 'unread' | 'read';

export type FolderInfo = NonNullFields<Schemas['FolderDto'], 'fullName' | 'name'>;

export interface NewMailNoticeFolder {
  fullName: string;
  displayName: string;
  isCurrent: boolean;
  recentCount?: number;
}

export interface NewMailNotice {
  hasCurrentFolder: boolean;
  currentFolderDisplayName: string;
  firstOtherFolderName?: string;
  firstOtherFolderFullName?: string;
  otherFolderCount: number;
  isInitial?: boolean;
  folders?: NewMailNoticeFolder[];
}

export type AuthStatus = Schemas['AuthStatusDto'];

export type DomainAuth = Schemas['DomainAuthDto'];

export type FromHeader = Schemas['FromHeaderDto'];

export type AiAnalysisSummary = Schemas['AiAnalysisSummaryDto'];

export type AiPromptPreview = Schemas['AiPromptPreviewDto'];

export type AiMailAnalysis = Schemas['AiMailAnalysisResponse'];

export type DispatchItemResult = Schemas['DispatchItemResult'];

export type DispatchResult = Schemas['DispatchResultDto'];

export type MailSummary = NonNullFields<Schemas['MailSummaryDto'], 'subject' | 'from' | 'sentDate'>;

export type MailPageMeta = Schemas['MailPageMetaDto'];

export type MailDetail = NonNullFields<
  Schemas['MailDetailDto'],
  'folder' | 'subject' | 'from' | 'to' | 'sentDate' | 'textBody' | 'htmlBody' | 'attachments'
> & {
  /** 一覧の情報だけで仮表示中（本文・添付が未取得）の場合に true */
  isPlaceholder?: boolean;
};

export type ComposeMode = 'new' | 'reply' | 'replyAll' | 'forward' | 'draft';

export type SendMailRequest = Schemas['SendMailRequest'];

export type SendMailResult = Schemas['SendMailResultDto'];

export type DraftSaveResult = Schemas['DraftSaveResultDto'];

export type DomainInfo = Schemas['DomainInfoDto'];

/**
 * 受信側メールサーバーが DMARC 検証を開始した境界日付 (デフォルト: 2025/10/01)
 * これより以前のメールで DMARC 未検出の場合は、警告扱いとせず通常表示とする。
 * サーバー側設定 (/api/status の dmarcSupportDate) により動的に更新可能。空文字の場合は全期間検証。
 */
export let DMARC_SUPPORT_DATE = '2025/10/01';

export function setDmarcSupportDate(dateStr?: string | null): void {
  if (dateStr === undefined || dateStr === null) return;
  DMARC_SUPPORT_DATE = dateStr.trim();
}

/**
 * 特殊フォルダー判定用パターン（カンマ区切り、サーバーから動的に同期可能）
 */
export let ARCHIVE_FOLDER_PATTERNS = 'Archive,アーカイブ';
export function setFolderPatterns(patterns?: {
  archive?: string;
} | null): void {
  if (!patterns) return;
  if (patterns.archive) ARCHIVE_FOLDER_PATTERNS = patterns.archive.trim();
}

export function setArchiveFolderPatterns(patterns?: string | null): void {
  if (patterns === undefined || patterns === null) return;
  ARCHIVE_FOLDER_PATTERNS = patterns.trim();
}

export function matchesFolderPatterns(folderName: string | null | undefined, patternsStr: string): boolean {
  if (!folderName || !folderName.trim()) return false;
  if (!patternsStr || !patternsStr.trim()) return false;
  const lower = folderName.trim().toLowerCase();
  const patterns = patternsStr.split(',');
  for (const p of patterns) {
    const target = p.trim();
    if (target) {
      if (lower.includes(target.toLowerCase()) || folderName.includes(target)) {
        return true;
      }
    }
  }
  return false;
}

export function isArchiveFolder(folderName?: string | null, role?: FolderRole | null): boolean {
  if (role === 'ARCHIVE') return true;
  return matchesFolderPatterns(folderName, ARCHIVE_FOLDER_PATTERNS);
}

export function isSentFolder(_folderName?: string | null, role?: FolderRole | null): boolean {
  return role === 'SENT';
}

export function isDraftFolder(_folderName?: string | null, role?: FolderRole | null): boolean {
  return role === 'DRAFTS';
}

/**
 * DMARC の境界日判定に使う受信日時。
 * `Date` ヘッダー (sentDate) は送信者が自由に設定でき警告を回避できるため、受信サーバーが付ける日時だけを使う。
 */
export function getReceivedDate(mail: {
  receivedDate?: string | null;
  internalDate?: string | null;
}): string | null {
  return mail.receivedDate || mail.internalDate || null;
}

export function isBeforeDmarcSupport(dateStr?: string | null): boolean {
  if (!DMARC_SUPPORT_DATE) return false;
  if (!dateStr || dateStr.trim() === '') return false;
  const clean = dateStr.trim().replace(/-/g, '/');
  return clean.substring(0, 10) < DMARC_SUPPORT_DATE;
}

/**
 * 送信済み (Sent) または下書き (Draft) フォルダーかどうかを判定 (一般的なIMAP仕様準拠)
 * 安全のため、フォルダー名による判定を行わず RFC 6154 SPECIAL-USE 属性 (role) のみで判定
 */
export function isSentOrDraftsFolder(_folderName?: string | null, role?: FolderRole | null): boolean {
  return role === 'SENT' || role === 'DRAFTS';
}

/**
 * 迷惑メールフォルダーかどうかを判定 (Junk, Spam等)
 * 安全のため、フォルダー名による判定を行わず RFC 6154 SPECIAL-USE 属性 (role === 'JUNK') のみで判定
 */
export function isSpamFolder(_folderName?: string | null, role?: FolderRole | null): boolean {
  return role === 'JUNK';
}

/**
 * ごみ箱フォルダーかどうかを判定
 * 安全のため（通常フォルダーの誤削除防止）、フォルダー名による判定を行わず
 * RFC 6154 SPECIAL-USE 属性 (role === 'TRASH') のみで厳格に判定
 */
export function isTrashFolder(_folderName?: string | null, role?: FolderRole | null): boolean {
  return role === 'TRASH';
}

/**
 * システム予約フォルダー（削除や名前変更が禁止されるフォルダー）かどうかを判定
 * RFC 6154 SPECIAL-USE 属性 (role && role !== 'OTHER') を最優先で判定
 */
export function isSystemFolder(folderName?: string | null, role?: FolderRole | null): boolean {
  if (role && role !== 'OTHER') return true;
  if (!folderName || !folderName.trim()) return false;
  const lower = folderName.trim().toLowerCase();
  if (lower === 'inbox') return true;
  if (isArchiveFolder(folderName, role)) return true;
  return false;
}

export type QuotaInfo = Schemas['QuotaDto'];

export type SortRuleField = Schemas['SortRuleConditionDto']['field'];

export type SortRuleCondition = Schemas['SortRuleConditionDto'];

export type SortRule = Schemas['SortRuleDto'];

export type SortRuleListResponse = Schemas['SortRuleListResponse'];

export type SortRuleTestSample = Schemas['SortRuleTestSampleDto'];

export type SortRuleTestChunkResult = Schemas['SortRuleTestChunkResponse'];

export type SortRuleImportResponse = Schemas['SortRuleImportResponse'];

export interface ListUnsubscribeInfo {
  hasListUnsubscribe: boolean;
  isOneClickSupported: boolean;
  httpsUrl: string | null;
  mailtoUrl: string | null;
}

/**
 * RFC 2369 (List-Unsubscribe) および RFC 8058 (List-Unsubscribe-Post: List-Unsubscribe=One-Click) を解析します。
 */
export function parseListUnsubscribeInfo(rawAllHeaders?: string | null): ListUnsubscribeInfo {
  if (!rawAllHeaders || !rawAllHeaders.trim()) {
    return {
      hasListUnsubscribe: false,
      isOneClickSupported: false,
      httpsUrl: null,
      mailtoUrl: null,
    };
  }

  // RFC 5322 folding (CRLF/LF + LWSP) を展開
  const unfolded = rawAllHeaders.replace(/\r?\n[ \t]+/g, ' ');
  const lines = unfolded.split(/\r?\n/);

  let listUnsubscribeValue = '';
  let listUnsubscribePostValue = '';

  for (const line of lines) {
    const colonIdx = line.indexOf(':');
    if (colonIdx <= 0) continue;
    const name = line.slice(0, colonIdx).trim().toLowerCase();
    const value = line.slice(colonIdx + 1).trim();
    if (name === 'list-unsubscribe' && !listUnsubscribeValue) {
      listUnsubscribeValue = value;
    } else if (name === 'list-unsubscribe-post' && !listUnsubscribePostValue) {
      listUnsubscribePostValue = value;
    }
  }

  let httpsUrl: string | null = null;
  let mailtoUrl: string | null = null;

  if (listUnsubscribeValue) {
    const uriMatches = listUnsubscribeValue.match(/<([^>]+)>/g);
    if (uriMatches) {
      for (const raw of uriMatches) {
        const uri = raw.slice(1, -1).trim();
        const lower = uri.toLowerCase();
        if (!httpsUrl && lower.startsWith('https://')) {
          httpsUrl = uri;
        } else if (!mailtoUrl && lower.startsWith('mailto:')) {
          mailtoUrl = uri;
        }
      }
    }
  }

  const hasOneClickPost = /\bList-Unsubscribe\s*=\s*One-Click\b/i.test(listUnsubscribePostValue);

  return {
    hasListUnsubscribe: Boolean(listUnsubscribeValue),
    isOneClickSupported: Boolean(httpsUrl && hasOneClickPost),
    httpsUrl,
    mailtoUrl,
  };
}

export type LoginHistoryEntry = Schemas['LoginHistoryEntry'];

export type LoginHistoryGroup = Schemas['LoginHistoryGroupDto'];

export * from '../utils/domainUtils';
export * from '../utils/mailFormatters';
