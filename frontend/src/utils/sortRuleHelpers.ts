import {
  FolderInfo,
  FolderRole,
  SortRule,
  SortRuleField,
  formatFolderDisplayName,
} from '../types/mail';

export const ALL_FIELDS: SortRuleField[] = ['FROM_DOMAIN', 'FROM', 'TO_OR_CC', 'SUBJECT'];
export const MAX_CONDITIONS_PER_RULE = 3;

export function getFieldGroup(field: SortRuleField): string {
  return field === 'FROM_DOMAIN' || field === 'FROM' ? 'FROM_GROUP' : field;
}

export function normalizeDomainInput(value: string): string {
  return value.trim().replace(/^[@.]+/, '').trim().toLowerCase();
}

export function getFieldLabel(field: SortRuleField): string {
  switch (field) {
    case 'FROM_DOMAIN':
      return '差出人ドメイン';
    case 'FROM':
      return '差出人';
    case 'TO_OR_CC':
      return '宛先またはCc';
    case 'SUBJECT':
      return '題名';
  }
}

export function normalizeClientRules(rawRules?: SortRule[]): SortRule[] {
  return (rawRules || []).map((r) => ({
    ...r,
    enabled: r.enabled !== false,
  }));
}

export function sanitizeRulesForFolders(
  rawRules: SortRule[] | undefined,
  selectableFolders: FolderInfo[],
  shouldValidateFolders: boolean
): { rules: SortRule[]; changed: boolean } {
  const normalized = normalizeClientRules(rawRules);
  if (!shouldValidateFolders) {
    return { rules: normalized, changed: false };
  }
  const folderMap = new Map<string, string>();
  for (const f of selectableFolders) {
    if (f.fullName) {
      folderMap.set(f.fullName.trim().toLowerCase(), f.fullName);
    }
  }
  let changed = false;
  const sanitized = normalized.map((r) => {
    const trimmed = (r.targetFolder || '').trim();
    if (!trimmed) {
      if (r.enabled !== false || r.targetFolder !== '') {
        changed = true;
      }
      return { ...r, targetFolder: '', enabled: false };
    }
    const canonical = folderMap.get(trimmed.toLowerCase());
    if (!canonical) {
      changed = true;
      return { ...r, targetFolder: '', enabled: false };
    }
    if (canonical !== r.targetFolder) {
      return { ...r, targetFolder: canonical };
    }
    return r;
  });
  return { rules: sanitized, changed };
}

export function createClientRuleId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `rule-${Date.now()}-${Math.random().toString(36).slice(2, 9)}`;
}

export function resolveFolderLabel(
  folders: FolderInfo[],
  folderName: string
): { label: string; role?: FolderRole; exists: boolean } {
  const found = folders.find((f) => f.fullName === folderName);
  if (found) {
    return { label: formatFolderDisplayName(found.fullName, found.role), role: found.role, exists: true };
  }
  return { label: folderName, role: undefined, exists: false };
}
