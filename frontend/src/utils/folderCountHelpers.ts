import { DispatchResult, FolderInfo } from '../types/mail';

/** メールの移動に合わせて、移動元と移動先の件数を増減する */
export function applyMoveFolderCounts(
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

/** 振り分けで動いた未読メールを、移動先ごとに数える */
export function countUnreadByTarget(
  data: DispatchResult,
  unreadUids: ReadonlySet<number>
): Record<string, number> {
  const counts: Record<string, number> = {};
  for (const { uid, status, targetFolder } of data.results ?? []) {
    if (status === 'MOVED' && targetFolder && unreadUids.has(uid)) {
      counts[targetFolder] = (counts[targetFolder] || 0) + 1;
    }
  }
  return counts;
}
