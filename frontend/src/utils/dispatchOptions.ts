import { ARCHIVE_FOLDER_PATTERNS, FolderInfo, MailSummary, isArchiveFolder } from '../types/mail';

export interface DispatchOptions {
  /** フラグ付きのメールも振り分けるか */
  includeFlagged: boolean;
}

/** 未設定のメールの移動先。サーバーが実際に使うフォルダー（`resolveArchiveFolder`）と同じ決め方にする */
const resolveArchiveFolder = (folders: FolderInfo[]): string =>
  folders.find((f) => f.role === 'ARCHIVE')?.fullName ||
  ARCHIVE_FOLDER_PATTERNS.split(',')[0].trim() ||
  'Archive';

/** 振り分け先が今のフォルダーで、振り分けても動かないメールかどうか */
export function staysOnDispatch(
  mail: Pick<MailSummary, 'sortTargetFolder'>,
  sourceFolder: string,
  folders: FolderInfo[]
): boolean {
  return (mail.sortTargetFolder || resolveArchiveFolder(folders)) === sourceFolder;
}

/**
 * 未設定のメールをアーカイブへ振り分けることの説明文。元がアーカイブなら出さない。
 */
export function dispatchUnsetNote(sourceFolder: string, folders: FolderInfo[]): string | null {
  const sourceRole = folders.find((f) => f.fullName === sourceFolder)?.role;
  if (isArchiveFolder(sourceFolder, sourceRole)) return null;

  return `振り分け先が未設定のメールは「${resolveArchiveFolder(folders)}」へ振り分けます。`;
}

/**
 * 振り分けの確認に出す選択肢。既定ではチェックなし（1 件ずつの処理と同じく、フラグ付きも振り分ける）。
 */
export function dispatchConfirmOptions() {
  return [
    {
      key: 'excludeFlagged',
      label: 'フラグ付きは振り分けない',
    },
  ];
}

export const toDispatchOptions = (checkedKeys: ReadonlySet<string>): DispatchOptions => ({
  includeFlagged: !checkedKeys.has('excludeFlagged'),
});
