// IMAP メールビューア共通型定義

export interface ServerConfig {
  id: string;
  host: string;
  port: number;
  sslEnable: boolean;
}

export interface OAuthProviderInfo {
  id: string;
  displayName: string;
  role?: 'MAIL' | 'APP_LOGIN';
}

export interface AppUserInfo {
  userId: string;
  providerId: string;
  displayName: string;
  email?: string | null;
}

export interface AccountSession {
  id: string;
  serverId: string;
  username: string;
  authType?: 'PASSWORD' | 'OAUTH2';
  oauthProvider?: string;
}

export type FolderRole = 'INBOX' | 'TRASH' | 'SENT' | 'DRAFTS' | 'JUNK' | 'ARCHIVE' | 'OTHER';

export type SearchCondition = 'all' | 'starred' | 'flagged' | 'unread' | 'read';

export interface FolderInfo {
  fullName: string;
  name: string;
  holdsMessages: boolean;
  messageCount?: number | null;
  unreadCount?: number | null;
  uidNext?: number | null;
  role?: FolderRole;
  recentCount?: number | null;
}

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

export interface AuthStatus {
  status: string; // pass, fail, softfail, neutral, none, temperror, permerror
  domain?: string | null;
  details?: string | null;
  ip?: string | null; // 送信元リモートIP (smtp.remote-ip / client-ip)
}

export interface DomainAuth {
  authenticated: boolean;
  overallStatus: 'PASS' | 'FAIL' | 'WARNING' | 'NONE';
  spf?: AuthStatus | null;
  dkim?: AuthStatus | null;
  dmarc?: AuthStatus | null;
  bimi?: AuthStatus | null;
  authServId?: string | null;
  rawHeader?: string | null;
}

export interface FromHeader {
  name: string;      // 表示名（例: "GitHub", "山田 太郎"）
  address: string;   // メールアドレス（例: "notifications@github.com", "yamada@example.com"）
  domain: string;    // 送信元ドメイン（例: "github.com", "example.com"）
  raw: string;       // ヘッダ完全文字列表現（例: "山田 太郎 <yamada@example.com>"）
}

export interface FolderUidsResponse {
  uids: number[];
  count: number;
}

export interface AiAnalysisSummary {
  phishingScore: number;
  phishingRank: '安全' | '要注意' | '危険' | string;
  qualityScore: number;
  qualityRank: '優良' | '標準' | '要改善' | string;
}

export interface AiPromptPreview {
  promptVersion: string;
  systemPrompt: string;
  userPrompt: string;
}

export interface AiMailAnalysis {
  phishingScore: number;
  phishingRank: '安全' | '要注意' | '危険' | string;
  qualityScore: number;
  qualityRank: '優良' | '標準' | '要改善' | string;
  appliedMode: string;
  advice: string;
  securityReasons: string[];
  qualityReasons: string[];
  provider: string;
  model: string;
  cached: boolean;
  analyzedAt: string;
  promptVersion?: string | null;
}

export interface DispatchItemResult {
  uid: number;
  targetFolder: string;
  status: 'MOVED' | 'SKIPPED' | string;
  destUid?: number | null;
}

export interface DispatchResult {
  success: boolean;
  totalProcessed: number;
  movedCount: number;
  skippedCount: number;
  destinations: Record<string, number>;
  results: DispatchItemResult[];
}

export interface MailSummary {
  uid: number;
  subject: string;
  from: string;
  sentDate: string;
  internalDate?: string | null;
  receivedDate?: string | null;
  seen: boolean;
  flagged?: boolean;
  hasAttachment: boolean;
  bimiLogoUrl?: string | null;
  authStatus?: string | null;
  dmarcDomain?: string | null;
  to?: string | null;
  cc?: string | null;
  bcc?: string | null;
  replyTo?: string | null;
  fromHeader?: FromHeader | null;
  authResult?: DomainAuth | null;
  fromCache?: boolean;
  aiAnalysisSummary?: AiAnalysisSummary | null;
  hasOneClickUnsubscribe?: boolean;
  sortTargetFolder?: string | null;
  // 一覧軽量化のため rawAllHeaders は除外。生ヘッダー全文は MailDetail から参照
}

export interface MailPageResponse {
  emails: MailSummary[];
  page: number;
  size: number;
  totalMessages: number;
  totalPages: number;
  hasPrevious: boolean;
  hasNext: boolean;
  folderTotalMessages?: number | null;
  folderUnreadMessages?: number | null;
  sortOrder?: string | null;
  sortSupported?: boolean | null;
}

export interface MailPageMeta {
  page: number;
  size: number;
  totalMessages: number;
  totalPages: number;
  hasPrevious: boolean;
  hasNext: boolean;
  folderTotalMessages?: number | null;
  folderUnreadMessages?: number | null;
  sortOrder?: string | null;
  sortSupported?: boolean | null;
  folderRecentMessages?: number | null;
}

export interface AttachmentItem {
  index: number;
  fileName: string;
  size?: number | null;
  contentType?: string | null;
}

export interface MailDetail {
  uid: number;
  folder: string;
  subject: string;
  from: string;
  to: string;
  cc?: string | null;
  bcc?: string | null;
  replyTo?: string | null;
  sentDate: string;
  internalDate?: string | null;
  receivedDate?: string | null;
  textBody: string;
  htmlBody: string;
  attachments: AttachmentItem[];
  seen: boolean;
  flagged?: boolean;
  bimiLogoUrl?: string | null;
  authResult?: DomainAuth | null;
  rawAllHeaders?: string | null;
  fromHeader?: FromHeader | null;
  isSpam?: boolean;
  role?: FolderRole;
  messageId?: string | null;
  references?: string | null;
  aiAnalysisSummary?: AiAnalysisSummary | null;
  hasOneClickUnsubscribe?: boolean;
}

export type ComposeMode = 'new' | 'reply' | 'replyAll' | 'forward' | 'draft';

export interface SendMailRequest {
  to: string[];
  cc: string[];
  bcc: string[];
  subject: string;
  textBody?: string | null;
  htmlBody?: string | null;
  inReplyTo?: string | null;
  references?: string | null;
  fromName?: string | null;
  draftUid?: number | null;
  draftFolder?: string | null;
}

export interface SendMailResult {
  success: boolean;
  messageId?: string | null;
  savedToSent: boolean;
  sentFolder?: string | null;
  sentUid?: number | null;
  warning?: string | null;
}

export interface DraftSaveResult {
  success: boolean;
  folder: string;
  uid?: number | null;
}

export interface DomainInfo {
  domain: string;
  registrableDomain?: string | null;
  registrationDate?: string | null;
  domainAgeDays?: number | null;
  isNewlyRegistered?: boolean | null;
  registrar?: string | null;
  error?: string | null;
}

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

export function isArchiveFolder(folderName?: string | null, role?: FolderRole): boolean {
  if (role === 'ARCHIVE') return true;
  return matchesFolderPatterns(folderName, ARCHIVE_FOLDER_PATTERNS);
}

export function isSentFolder(_folderName?: string | null, role?: FolderRole): boolean {
  return role === 'SENT';
}

export function isDraftFolder(_folderName?: string | null, role?: FolderRole): boolean {
  return role === 'DRAFTS';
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
export function isSentOrDraftsFolder(_folderName?: string | null, role?: FolderRole): boolean {
  return role === 'SENT' || role === 'DRAFTS';
}

/**
 * 迷惑メールフォルダーかどうかを判定 (Junk, Spam等)
 * 安全のため、フォルダー名による判定を行わず RFC 6154 SPECIAL-USE 属性 (role === 'JUNK') のみで判定
 */
export function isSpamFolder(_folderName?: string | null, role?: FolderRole): boolean {
  return role === 'JUNK';
}

/**
 * ごみ箱フォルダーかどうかを判定
 * 安全のため（通常フォルダーの誤削除防止）、フォルダー名による判定を行わず
 * RFC 6154 SPECIAL-USE 属性 (role === 'TRASH') のみで厳格に判定
 */
export function isTrashFolder(_folderName?: string | null, role?: FolderRole): boolean {
  return role === 'TRASH';
}

/**
 * システム予約フォルダー（削除や名前変更が禁止されるフォルダー）かどうかを判定
 * RFC 6154 SPECIAL-USE 属性 (role && role !== 'OTHER') を最優先で判定
 */
export function isSystemFolder(folderName?: string | null, role?: FolderRole): boolean {
  if (role && role !== 'OTHER') return true;
  if (!folderName || !folderName.trim()) return false;
  const lower = folderName.trim().toLowerCase();
  if (lower === 'inbox') return true;
  if (isArchiveFolder(folderName, role)) return true;
  return false;
}

export interface QuotaInfo {
  supported: boolean;
  usageKb: number;
  limitKb: number;
  usagePercent: number;
}

export type SortRuleField = 'FROM_DOMAIN' | 'FROM' | 'TO_OR_CC' | 'SUBJECT';

export interface SortRuleCondition {
  field: SortRuleField;
  value: string;
  caseSensitive: boolean;
}

export interface SortRule {
  id: string;
  conditions: SortRuleCondition[];
  targetFolder: string;
  enabled: boolean;
}

export interface SortRuleListResponse {
  rules: SortRule[];
  maxRules: number;
}

export interface SortRuleTestSample {
  uid: number;
  subject: string;
  from: string;
}

export interface SortRuleTestChunkResult {
  processedCount: number;
  cachedCount: number;
  fetchedCount: number;
  ruleHitCounts: Record<string, number>;
  unmatchedCount: number;
  ruleSamples: Record<string, SortRuleTestSample[]>;
  unmatchedSamples: SortRuleTestSample[];
  unmatchedDomainCounts: Record<string, number>;
}

export interface SortRuleImportResponse {
  rules: SortRule[];
  importedCount: number;
  maxRules: number;
}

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

export interface LoginHistoryEntry {
  id: string;
  timestamp: number;
  success: boolean;
  authType: string;
  provider?: string | null;
  ipAddress: string;
  clientInfo: string;
  reason?: string | null;
}

export interface LoginHistoryGroup {
  key: string;
  label: string;
  entries: LoginHistoryEntry[];
}

export interface LoginHistoryResponse {
  activeAccount?: LoginHistoryGroup | null;
  appUser?: LoginHistoryGroup | null;
  ttlDays: number;
  storageType: string;
}

export * from '../utils/domainUtils';
export * from '../utils/mailFormatters';
