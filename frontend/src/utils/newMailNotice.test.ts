import { describe, expect, it } from 'vitest';
import type { FolderInfo } from '../types/mail';
import { evaluateInitialNewMailFromRecent } from './newMailNotice';

const folder = (overrides: Partial<FolderInfo> & { fullName: string }): FolderInfo => ({
  name: overrides.fullName,
  holdsMessages: true,
  role: 'OTHER',
  recentCount: 0,
  ...overrides,
});

describe('evaluateInitialNewMailFromRecent', () => {
  it('returns null when no eligible folder has recent messages', () => {
    const folders: FolderInfo[] = [
      folder({ fullName: 'INBOX', role: 'INBOX', recentCount: 0 }),
      folder({ fullName: 'Trash', role: 'TRASH', recentCount: 3 }),
      folder({ fullName: 'Sent', role: 'SENT', recentCount: 2 }),
      folder({ fullName: 'Drafts', role: 'DRAFTS', recentCount: 1 }),
      folder({ fullName: 'Junk', role: 'JUNK', recentCount: 4 }),
      folder({ fullName: 'Archive', role: 'ARCHIVE', recentCount: 5 }),
      folder({ fullName: 'Container', holdsMessages: false, recentCount: 2 }),
    ];

    expect(evaluateInitialNewMailFromRecent(folders, 'INBOX')).toBeNull();
  });

  it('builds notice distinguishing current folder and other folders', () => {
    const folders: FolderInfo[] = [
      folder({ fullName: 'INBOX', role: 'INBOX', recentCount: 2 }),
      folder({ fullName: 'Work', role: 'OTHER', recentCount: 3 }),
      folder({ fullName: 'Alerts', role: 'OTHER', recentCount: 1 }),
      folder({ fullName: 'Trash', role: 'TRASH', recentCount: 9 }),
    ];

    const notice = evaluateInitialNewMailFromRecent(folders, 'INBOX', false);

    expect(notice).not.toBeNull();
    expect(notice?.hasCurrentFolder).toBe(true);
    expect(notice?.firstOtherFolderFullName).toBe('Work');
    expect(notice?.otherFolderCount).toBe(2);
    expect(notice?.isInitial).toBe(false);
    expect(notice?.folders).toHaveLength(3);
    expect(notice?.folders?.[0]).toMatchObject({
      fullName: 'INBOX',
      isCurrent: true,
      recentCount: 2,
    });
  });

  it('sets hasCurrentFolder=false when recent mail is only in another folder', () => {
    const folders: FolderInfo[] = [
      folder({ fullName: 'INBOX', role: 'INBOX', recentCount: 0 }),
      folder({ fullName: 'Receipts', role: 'OTHER', recentCount: 1 }),
    ];

    const notice = evaluateInitialNewMailFromRecent(folders, 'INBOX', true);
    expect(notice).toMatchObject({
      hasCurrentFolder: false,
      firstOtherFolderFullName: 'Receipts',
      otherFolderCount: 1,
      isInitial: true,
    });
  });
});
