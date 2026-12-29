import { FolderInfo } from '../types/mail';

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
