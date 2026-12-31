import { ARCHIVE_FOLDER_PATTERNS, FolderInfo, isArchiveFolder } from '../types/mail';

export interface DispatchOptions {
  /** フラグ付きのメールも振り分けるか */
  includeFlagged: boolean;
}

/**
 * 未設定のメールをアーカイブへ振り分けることの説明文。元がアーカイブなら出さない。
 * 移動先の名前は、サーバーが実際に使うフォルダー（`resolveArchiveFolder`）と同じ決め方にする。
 */
export function dispatchUnsetNote(sourceFolder: string, folders: FolderInfo[]): string | null {
  const sourceRole = folders.find((f) => f.fullName === sourceFolder)?.role;
  if (isArchiveFolder(sourceFolder, sourceRole)) return null;

  const archiveFolder =
    folders.find((f) => f.role === 'ARCHIVE')?.fullName ||
    ARCHIVE_FOLDER_PATTERNS.split(',')[0].trim() ||
    'Archive';
  return `振り分け先が未設定のメールは「${archiveFolder}」へ振り分けます。`;
}

/**
 * 振り分けの確認に出す選択肢。既定でチェックあり（フラグ付きを残す）。
 */
export function dispatchConfirmOptions() {
  return [
    {
      key: 'excludeFlagged',
      label: 'フラグ付きのメールは振り分けない',
      defaultChecked: true,
    },
  ];
}

export const toDispatchOptions = (checkedKeys: ReadonlySet<string>): DispatchOptions => ({
  includeFlagged: !checkedKeys.has('excludeFlagged'),
});
