import type { Page } from '@playwright/test';
import type { components } from '../src/api/schema';

type Schemas = components['schemas'];

const ACCOUNT = 'me@example.com';

function folder(
  fullName: string,
  role: Schemas['FolderDto']['role'],
  messageCount: number,
  unreadCount: number
): Schemas['FolderDto'] {
  return { fullName, name: fullName, role, messageCount, unreadCount, recentCount: 0, holdsMessages: true };
}

const FOLDERS = [
  folder('INBOX', 'INBOX', 10, 2),
  folder('Drafts', 'DRAFTS', 0, 0),
  folder('Trash', 'TRASH', 0, 0),
  folder('Work', 'OTHER', 10, 0),
];

const STATUS: Schemas['SessionStatusResponseDto'] = {
  loggedIn: true,
  appLoggedIn: false,
  aiAnalysisEnabled: false,
  activeAccountId: 'a1',
  username: ACCOUNT,
  accounts: [{ id: 'a1', username: ACCOUNT, authType: 'PASSWORD', serverId: 'default' }],
  servers: [{ id: 'default', host: 'imap.example.com', port: 993, sslEnable: true }],
  oauthProviders: [],
  archiveFolderPatterns: 'Archive',
  folderPatterns: { archive: 'Archive' },
  dmarcSupportDate: '',
};

const PAGE_SIZE = 5;

// 1ページ目の表示分と、次ページの先読み分
const EMAILS = Array.from({ length: PAGE_SIZE * 2 }, (_, i): Schemas['MailSummaryDto'] => ({
  uid: 101 + i,
  subject: `件名${i + 1}`,
  from: `送信者${i + 1}`,
  to: ACCOUNT,
  seen: i >= 2,
  flagged: false,
  hasAttachment: false,
  hasOneClickUnsubscribe: false,
  fromCache: false,
  // メール 4 だけは、受信箱に残す設定にする
  sortTargetFolder: i === 3 ? 'INBOX' : undefined,
  receivedDate: '2026-12-24T03:00:00Z',
}));

const PAGE_META: Schemas['MailPageMetaDto'] = {
  page: 1,
  size: PAGE_SIZE,
  totalMessages: EMAILS.length,
  totalPages: 2,
  folderTotalMessages: EMAILS.length,
  hasNext: true,
  hasPrevious: false,
  sortSupported: true,
};

const QUOTA: Schemas['QuotaDto'] = { supported: true, limitKb: 1000, usageKb: 400, usagePercent: 40 };
const SORT_RULES: Schemas['SortRuleListResponse'] = { rules: [], maxRules: 300 };
const SENDERS: Schemas['SortRuleSendersResponse'] = {
  senders: [
    { address: 'taro@gmail.com', count: 6 },
    { address: 'news@mail.shop.example', count: 4 },
  ],
  unknownCount: 0,
};

function mailDetail(uid: number): Schemas['MailDetailDto'] | undefined {
  const summary = EMAILS.find((mail) => mail.uid === uid);
  return summary && { ...summary, folder: 'INBOX', isSpam: false, htmlBody: '<p>本文</p>', textBody: '本文', attachments: [] };
}

const sse = (event: string, data: unknown) => `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`;

/**
 * ログイン済みの画面を IMAP サーバーなしで表示するための API モック。
 * 型は OpenAPI から生成したものを使うため、API が変わると型検査で気づける。
 */
export async function mockLoggedInApi(page: Page, newMailCount = 0): Promise<void> {
  const folderCounts = FOLDERS.map((f) => (f.role === 'INBOX' ? { ...f, recentCount: newMailCount } : f));
  await page.route('**/api/**', (route) => {
    const { pathname, searchParams } = new URL(route.request().url());
    if (pathname === '/api/messages/stream') {
      const pageNo = Number(searchParams.get('page') ?? 1);
      return route.fulfill({
        contentType: 'text/event-stream',
        body:
          sse('meta', { ...PAGE_META, page: pageNo, hasNext: pageNo < PAGE_META.totalPages, hasPrevious: pageNo > 1 }) +
          sse('chunk', { chunkIndex: 0, emails: EMAILS.slice(0, PAGE_SIZE) }) +
          sse('prefetch', { emails: EMAILS.slice(PAGE_SIZE) }) +
          sse('done', {}),
      });
    }
    const detail = mailDetail(Number(pathname.match(/^\/api\/messages\/(\d+)$/)?.[1]));
    if (detail) return route.fulfill({ json: detail });

    const json: Record<string, unknown> = {
      '/api/status': STATUS,
      '/api/folders': FOLDERS,
      '/api/folders/counts': folderCounts,
      '/api/quota': QUOTA,
      '/api/sort-rules': SORT_RULES,
      '/api/sort-rules/senders': SENDERS,
      '/api/messages/uids': { uids: EMAILS.map((mail) => mail.uid) },
    };
    if (pathname in json) return route.fulfill({ json: json[pathname] });
    return route.fulfill({ status: 404, json: { error: `モックがありません: ${pathname}` } });
  });
}
