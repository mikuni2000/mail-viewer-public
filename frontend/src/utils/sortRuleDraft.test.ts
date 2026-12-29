import { describe, expect, it } from 'vitest';
import type { FolderInfo, SortRuleCondition } from '../types/mail';
import { validateSortRuleDraft } from './sortRuleDraft';

const folders = [{ fullName: 'Work', name: 'Work' }] as unknown as FolderInfo[];

const cond = (
  field: SortRuleCondition['field'],
  value: string,
  caseSensitive = false
): SortRuleCondition => ({ field, value, caseSensitive });

function firstError(conditions: SortRuleCondition[], targetFolder = 'Work') {
  const result = validateSortRuleDraft(conditions, targetFolder, folders);
  return result.ok ? undefined : result.error;
}

describe('validateSortRuleDraft', () => {
  it('normalizes domain conditions but keeps other values as entered', () => {
    expect(
      validateSortRuleDraft(
        [cond('FROM_DOMAIN', ' @Example.COM ', true), cond('SUBJECT', ' 請求 ', true)],
        ' work ',
        folders
      )
    ).toEqual({
      ok: true,
      conditions: [cond('FROM_DOMAIN', 'example.com'), cond('SUBJECT', ' 請求 ', true)],
      targetFolder: 'Work',
    });
  });

  it.each([
    ['no conditions', [], 'Work', '少なくとも1つの条件を指定してください'],
    ['duplicate field', [cond('SUBJECT', 'a'), cond('SUBJECT', 'b')], 'Work', '同じ条件項目（題名）は重複指定できません'],
    ['exclusive fields', [cond('FROM', 'a'), cond('FROM_DOMAIN', 'b.com')], 'Work', '「差出人ドメイン」と「差出人」は同時に指定できません'],
    ['blank value', [cond('FROM', '  ')], 'Work', '条件（差出人）の検索文字列を入力してください'],
    ['domain that is blank once normalized', [cond('FROM_DOMAIN', '@')], 'Work', '条件（差出人ドメイン）の検索文字列を入力してください'],
    ['no folder', [cond('FROM', 'a')], ' ', '振り分け先フォルダーを選択してください'],
    ['unknown folder', [cond('FROM', 'a')], 'Gone', '存在するフォルダーを選択してください'],
  ])('rejects %s', (_name, conditions, targetFolder, message) => {
    expect(firstError(conditions, targetFolder)).toBe(message);
  });

  it('reports errors in the order the form shows its fields', () => {
    expect(firstError([cond('FROM', ''), cond('FROM', 'a')], '')).toBe(
      '条件（差出人）の検索文字列を入力してください'
    );
    expect(firstError([cond('FROM', 'a'), cond('FROM', '')], '')).toBe(
      '同じ条件項目（差出人）は重複指定できません'
    );
  });
});
