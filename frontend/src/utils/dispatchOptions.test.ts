import { describe, expect, it } from 'vitest';
import type { FolderInfo } from '../types/mail';
import { dispatchConfirmOptions, dispatchUnsetNote, staysOnDispatch, toDispatchOptions } from './dispatchOptions';

const folder = (fullName: string, role: FolderInfo['role']): FolderInfo => ({
  fullName,
  name: fullName,
  role,
  holdsMessages: true,
});
const folders = [folder('INBOX', 'INBOX'), folder('保管', 'ARCHIVE')];

describe('dispatchUnsetNote', () => {
  it('未設定のメールの移動先を、実際のアーカイブフォルダーの名前で示す', () => {
    expect(dispatchUnsetNote('INBOX', folders)).toBe(
      '振り分け先が未設定のメールは「保管」へ振り分けます。'
    );
  });

  it('元がアーカイブなら説明を出さない', () => {
    expect(dispatchUnsetNote('保管', folders)).toBeNull();
  });
});

describe('staysOnDispatch', () => {
  it.each([
    ['振り分け先が受信箱のメールは、受信箱では動かない', 'INBOX', 'INBOX', true],
    ['振り分け先が別のフォルダーなら動く', 'Work', 'INBOX', false],
    ['未設定のメールは、アーカイブでは動かない', null, '保管', true],
    ['未設定のメールは、受信箱からは動く', null, 'INBOX', false],
  ])('%s', (_, sortTargetFolder, source, expected) => {
    expect(staysOnDispatch({ sortTargetFolder }, source, folders)).toBe(expected);
  });
});

describe('dispatchConfirmOptions / toDispatchOptions', () => {
  it('フラグ付きを除外する選択肢を返す', () => {
    expect(dispatchConfirmOptions()).toEqual([
      {
        key: 'excludeFlagged',
        label: 'フラグ付きは振り分けない',
      },
    ]);
  });

  it('チェックしたときだけフラグ付きを振り分け対象から外す', () => {
    expect(toDispatchOptions(new Set(['excludeFlagged']))).toEqual({
      includeFlagged: false,
    });
    expect(toDispatchOptions(new Set())).toEqual({
      includeFlagged: true,
    });
  });
});
