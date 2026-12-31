import { describe, expect, it } from 'vitest';
import type { FolderInfo } from '../types/mail';
import { dispatchConfirmOptions, dispatchUnsetNote, toDispatchOptions } from './dispatchOptions';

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

describe('dispatchConfirmOptions / toDispatchOptions', () => {
  it('フラグ付きを除外する選択肢を既定 ON で返す', () => {
    expect(dispatchConfirmOptions()).toEqual([
      {
        key: 'excludeFlagged',
        label: 'フラグ付きのメールは振り分けない',
        defaultChecked: true,
      },
    ]);
  });

  it('チェックが外れたときだけフラグ付きも振り分け対象に含める', () => {
    expect(toDispatchOptions(new Set(['excludeFlagged']))).toEqual({
      includeFlagged: false,
    });
    expect(toDispatchOptions(new Set())).toEqual({
      includeFlagged: true,
    });
  });
});
