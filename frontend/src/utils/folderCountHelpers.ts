import { FolderInfo } from '../types/mail';

export function applyFolderCountDelta(
  folders: FolderInfo[],
  folderName: string,
  messageDelta: number,
  unreadDelta: number,
  uidNextDelta = 0
): FolderInfo[] {
  return folders.map((f) => {
    if (f.fullName !== folderName) return f;
    const newMsgCount = f.messageCount != null ? Math.max(0, f.messageCount + messageDelta) : null;
    const newUnreadCount = f.unreadCount != null ? Math.max(0, f.unreadCount + unreadDelta) : f.unreadCount;
    const newUidNext =
      uidNextDelta !== 0 && f.uidNext != null ? f.uidNext + uidNextDelta : f.uidNext;
    return {
      ...f,
      messageCount: newMsgCount,
      unreadCount: newUnreadCount,
      ...(uidNextDelta !== 0 ? { uidNext: newUidNext } : {}),
    };
  });
}

export function applyMoveFolderCounts(
  folders: FolderInfo[],
  sourceFolder: string,
  targetFolder: string,
  movedCount: number,
  unreadMovedCount: number
): FolderInfo[] {
  return folders.map((f) => {
    if (f.fullName === sourceFolder) {
      const newMsgCount = f.messageCount != null ? Math.max(0, f.messageCount - movedCount) : null;
      const newUnreadCount = f.unreadCount != null ? Math.max(0, f.unreadCount - unreadMovedCount) : f.unreadCount;
      return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount };
    }
    if (f.fullName === targetFolder) {
      const newMsgCount = f.messageCount != null ? f.messageCount + movedCount : null;
      const newUnreadCount = f.unreadCount != null ? f.unreadCount + unreadMovedCount : f.unreadCount;
      const newUidNext = f.uidNext != null ? f.uidNext + movedCount : f.uidNext;
      return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount, uidNext: newUidNext };
    }
    return f;
  });
}

export function applyDispatchFolderCounts(
  folders: FolderInfo[],
  sourceFolder: string,
  movedCount: number,
  unreadRemoved: number,
  destCounts: Record<string, number>,
  unreadByTarget: Record<string, number>
): FolderInfo[] {
  return folders.map((f) => {
    if (f.fullName === sourceFolder) {
      const newMsgCount = f.messageCount != null ? Math.max(0, f.messageCount - movedCount) : null;
      const newUnreadCount = f.unreadCount != null ? Math.max(0, f.unreadCount - unreadRemoved) : f.unreadCount;
      return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount };
    }
    const addedCount = destCounts[f.fullName];
    if (addedCount && addedCount > 0) {
      const addedUnread = unreadByTarget[f.fullName] || 0;
      const newMsgCount = f.messageCount != null ? f.messageCount + addedCount : null;
      const newUnreadCount = f.unreadCount != null ? f.unreadCount + addedUnread : f.unreadCount;
      const newUidNext = f.uidNext != null ? f.uidNext + addedCount : f.uidNext;
      return { ...f, messageCount: newMsgCount, unreadCount: newUnreadCount, uidNext: newUidNext };
    }
    return f;
  });
}
