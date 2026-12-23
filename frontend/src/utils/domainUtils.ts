import type { DomainInfo } from '../types/mail';

/**
 * RDAP / WHOIS ドメイン登録情報のクライアント側共通インメモリキャッシュ
 */
export const domainInfoCache = new Map<string, DomainInfo>();

const TWO_LEVEL_TLDS = new Set([
  'co.jp', 'ne.jp', 'or.jp', 'ac.jp', 'go.jp', 'ed.jp', 'gr.jp', 'lg.jp',
  'co.uk', 'org.uk', 'me.uk', 'ltd.uk', 'plc.uk', 'net.uk',
  'com.au', 'net.au', 'org.au', 'edu.au', 'gov.au',
  'co.nz', 'net.nz', 'org.nz',
  'com.tw', 'org.tw', 'idv.tw',
  'com.sg', 'edu.sg', 'gov.sg',
  'com.hk', 'edu.hk', 'gov.hk',
  'com.br', 'net.br',
  'co.kr', 'ne.kr', 'or.kr', 're.kr',
]);

const JP_LOCAL_GOV_LABELS = new Set([
  'metro', 'pref', 'city', 'town', 'vill', 'union',
]);

/**
 * ホスト名から組織ドメイン（登録可能ドメイン / eTLD+1）を抽出
 */
export function getRegistrableDomain(hostname?: string | null): string {
  if (!hostname) return '';
  let host = hostname.trim().toLowerCase();
  const colon = host.indexOf(':');
  if (colon >= 0) host = host.substring(0, colon);
  if (host.endsWith('.')) host = host.slice(0, -1);
  if (host.startsWith('www.')) host = host.substring(4);

  const parts = host.split('.');
  if (parts.length <= 2) return host;

  const lastTwo = parts[parts.length - 2] + '.' + parts[parts.length - 1];
  if (
    lastTwo === 'lg.jp' &&
    parts.length >= 4 &&
    JP_LOCAL_GOV_LABELS.has(parts[parts.length - 4])
  ) {
    return parts[parts.length - 4] + '.' + parts[parts.length - 3] + '.' + lastTwo;
  }
  if (TWO_LEVEL_TLDS.has(lastTwo) && parts.length >= 3) {
    return parts[parts.length - 3] + '.' + lastTwo;
  }
  if (
    parts[parts.length - 1] === 'jp' &&
    parts.length >= 3 &&
    JP_LOCAL_GOV_LABELS.has(parts[parts.length - 3])
  ) {
    return parts[parts.length - 3] + '.' + lastTwo;
  }
  return lastTwo;
}

/**
 * ホスト名を「サブドメイン部分」と「組織ドメイン部分」に分解
 */
export function splitHostForDisplay(
  hostname?: string | null,
  knownRegistrableDomain?: string | null
): {
  subdomain: string;
  registrableDomain: string;
} {
  if (!hostname || hostname === '-') {
    return { subdomain: '', registrableDomain: hostname || '' };
  }
  const cleanHost = hostname.trim();
  const regDomain = knownRegistrableDomain?.trim() || getRegistrableDomain(cleanHost);
  if (!regDomain || cleanHost.toLowerCase() === regDomain.toLowerCase()) {
    return { subdomain: '', registrableDomain: cleanHost };
  }

  const lowerHost = cleanHost.toLowerCase();
  const lowerReg = regDomain.toLowerCase();
  if (lowerHost.endsWith(lowerReg) && lowerHost.length > lowerReg.length) {
    const sub = cleanHost.slice(0, cleanHost.length - regDomain.length);
    return {
      subdomain: sub,
      registrableDomain: cleanHost.slice(cleanHost.length - regDomain.length),
    };
  }

  return { subdomain: '', registrableDomain: cleanHost };
}

/**
 * 国際化ドメイン（非ASCII文字）を常に実体であるASCII（Punycode: xn--...）に統一変換
 */
export function toAsciiDomain(domain?: string | null): string {
  if (!domain) return '';
  const trimmed = domain.trim();
  if (!trimmed) return '';
  try {
    return new URL('http://' + trimmed).hostname || trimmed;
  } catch {
    return trimmed;
  }
}

/**
 * メールアドレスのドメイン部を常に実体であるASCII（Punycode）に統一変換
 */
export function formatEmailAddressAscii(email?: string | null): string {
  if (!email) return '';
  const atIdx = email.lastIndexOf('@');
  if (atIdx === -1) return email;
  const localPart = email.slice(0, atIdx);
  const domainPart = email.slice(atIdx + 1);
  return `${localPart}@${toAsciiDomain(domainPart)}`;
}
