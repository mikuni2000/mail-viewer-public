import { describe, expect, it } from 'vitest';
import type { FolderInfo } from '../types/mail';
import {
  applyDispatchFolderCounts,
  applyFolderCountDelta,
  applyMoveFolderCounts,
} from './folderCountHelpers';

const createFolders = (): FolderInfo[] => [
  {
    name: 'INBOX',
    fullName: 'INBOX',
    role: 'INBOX',
    holdsMessages: true,
    messageCount: 10,
    unreadCount: 3,
    uidNext: 100,
  },
  {
    name: 'Archive',
    fullName: 'Archive',
    role: 'ARCHIVE',
    holdsMessages: true,
    messageCount: 5,
    unreadCount: 1,
    uidNext: 50,
  },
  {
    name: 'Work',
    fullName: 'Work',
    role: 'OTHER',
    holdsMessages: true,
    messageCount: 2,
    unreadCount: 0,
    uidNext: 20,
  },
];

describe('folderCountHelpers', () => {
  it('applyFolderCountDelta updates counts and uidNext, clamping at 0', () => {
    const updated = applyFolderCountDelta(createFolders(), 'INBOX', -15, -5, 2);
    expect(updated[0]).toMatchObject({
      messageCount: 0,
      unreadCount: 0,
      uidNext: 102,
    });
    expect(updated[1]).toMatchObject({
      messageCount: 5,
      unreadCount: 1,
      uidNext: 50,
    });
  });

  it('applyMoveFolderCounts transfers message/unread counts and advances target uidNext', () => {
    const updated = applyMoveFolderCounts(createFolders(), 'INBOX', 'Archive', 3, 2);
    expect(updated[0]).toMatchObject({
      messageCount: 7,
      unreadCount: 1,
      uidNext: 100,
    });
    expect(updated[1]).toMatchObject({
      messageCount: 8,
      unreadCount: 3,
      uidNext: 53,
    });
  });

  it('applyDispatchFolderCounts decrements source and increments each destination', () => {
    const updated = applyDispatchFolderCounts(
      createFolders(),
      'INBOX',
      4,
      2,
      { Archive: 3, Work: 1 },
      { Archive: 1, Work: 1 }
    );
    expect(updated[0]).toMatchObject({ messageCount: 6, unreadCount: 1 });
    expect(updated[1]).toMatchObject({ messageCount: 8, unreadCount: 2, uidNext: 53 });
    expect(updated[2]).toMatchObject({ messageCount: 3, unreadCount: 1, uidNext: 21 });
  });
});
