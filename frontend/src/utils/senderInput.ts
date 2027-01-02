import { toAsciiDomain } from './domainUtils';

const DOMAIN_PATTERN = /^[a-z0-9_-]+(\.[a-z0-9_-]+)+$/;

/** 入力された差出人（ドメインかアドレス）を読み取る。 */
export function parseSenderInput(raw: string): { value: string } | { error: string } {
  const text = raw.trim().toLowerCase();
  const at = text.lastIndexOf('@');
  const local = text.slice(0, Math.max(at, 0));
  const domain = toAsciiDomain(text.slice(at + 1));
  if (/[\s@]/.test(local) || !DOMAIN_PATTERN.test(domain)) {
    return { error: 'ドメインかアドレスの形が正しくありません' };
  }
  return { value: local ? `${local}@${domain}` : domain };
}
