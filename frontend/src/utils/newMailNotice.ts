import {
  FolderInfo,
  NewMailNotice,
  isTrashFolder,
  isSentOrDraftsFolder,
  isSpamFolder,
  isArchiveFolder,
  formatFolderDisplayName,
} from '../types/mail';

function buildNewMailNotice(
  newMailFolders: FolderInfo[],
  currentFolder: string,
  isInitial: boolean = true
): NewMailNotice | null {
  if (newMailFolders.length === 0) {
    return null;
  }

  const hasCurrentFolder = newMailFolders.some((f) => f.fullName === currentFolder);
  const otherFolders = newMailFolders.filter((f) => f.fullName !== currentFolder);
  return {
    hasCurrentFolder,
    currentFolderDisplayName: formatFolderDisplayName(currentFolder),
    firstOtherFolderName:
      otherFolders.length > 0
        ? formatFolderDisplayName(otherFolders[0].fullName)
        : undefined,
    firstOtherFolderFullName:
      otherFolders.length > 0 ? otherFolders[0].fullName : undefined,
    otherFolderCount: otherFolders.length,
    isInitial,
    folders: newMailFolders.map((folder) => ({
      fullName: folder.fullName,
      displayName: formatFolderDisplayName(folder.fullName, folder.role),
      isCurrent: folder.fullName === currentFolder,
      recentCount: folder.recentCount ?? 0,
    })),
  };
}

/**
 * 初回読み込み時に IMAP の \Recent 件数（recentCount > 0）から新着メールを判定します。
 */
export function evaluateInitialNewMailFromRecent(
  countsData: FolderInfo[],
  currentFolder: string,
  isInitial: boolean = true
): NewMailNotice | null {
  const newMailFolders = countsData.filter(
    (folder) =>
      folder.holdsMessages &&
      (folder.recentCount ?? 0) > 0 &&
      !isTrashFolder(folder.fullName, folder.role) &&
      !isSentOrDraftsFolder(folder.fullName, folder.role) &&
      !isSpamFolder(folder.fullName, folder.role) &&
      !isArchiveFolder(folder.fullName, folder.role)
  );
  return buildNewMailNotice(newMailFolders, currentFolder, isInitial);
}
