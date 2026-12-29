import type { FolderInfo, SortRuleCondition } from '../types/mail';
import { getFieldGroup, getFieldLabel, normalizeDomainInput } from './sortRuleHelpers';

export type SortRuleDraftResult =
  | { ok: true; conditions: SortRuleCondition[]; targetFolder: string }
  | { ok: false; error: string };

/** 差出人ドメインは表記ゆれ（先頭の @ や大文字）を正規化し、大文字・小文字の区別は常に無効とする。 */
function normalizeCondition(cond: SortRuleCondition): SortRuleCondition {
  return cond.field === 'FROM_DOMAIN'
    ? { ...cond, value: normalizeDomainInput(cond.value), caseSensitive: false }
    : cond;
}

/**
 * 振り分けルール編集フォームの入力を検証し、正規化した値または最初のエラーを返す。
 * 入力補助のための検証であり、最終的な検証はサーバー側 (`SortRuleManagementService`) が行う。
 */
export function validateSortRuleDraft(
  draftConditions: SortRuleCondition[],
  draftTargetFolder: string,
  availableFolders: FolderInfo[]
): SortRuleDraftResult {
  const fail = (error: string): SortRuleDraftResult => ({ ok: false, error });

  if (draftConditions.length === 0) {
    return fail('少なくとも1つの条件を指定してください');
  }

  const conditions = draftConditions.map(normalizeCondition);
  const seenFields = new Set<string>();
  const seenGroups = new Set<string>();
  for (const { field, value } of conditions) {
    if (seenFields.has(field)) {
      return fail(`同じ条件項目（${getFieldLabel(field)}）は重複指定できません`);
    }
    if (seenGroups.has(getFieldGroup(field))) {
      return fail('「差出人ドメイン」と「差出人」は同時に指定できません');
    }
    if (!value.trim()) {
      return fail(`条件（${getFieldLabel(field)}）の検索文字列を入力してください`);
    }
    seenFields.add(field);
    seenGroups.add(getFieldGroup(field));
  }

  const folderName = draftTargetFolder.trim().toLowerCase();
  if (!folderName) {
    return fail('振り分け先フォルダーを選択してください');
  }
  const folder = availableFolders.find((f) => f.fullName.toLowerCase() === folderName);
  if (!folder) {
    return fail('存在するフォルダーを選択してください');
  }
  return { ok: true, conditions, targetFolder: folder.fullName };
}
