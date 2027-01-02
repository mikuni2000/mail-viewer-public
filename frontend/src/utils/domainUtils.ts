const TWO_LEVEL_TLDS = new Set([
  'co.jp', 'ne.jp', 'or.jp', 'ac.jp', 'go.jp', 'ed.jp', 'gr.jp', 'lg.jp', 'ad.jp',
  'co.uk', 'org.uk', 'me.uk', 'ltd.uk', 'plc.uk', 'net.uk', 'ac.uk', 'gov.uk',
  'com.au', 'net.au', 'org.au', 'edu.au', 'gov.au',
  'co.nz', 'net.nz', 'org.nz', 'ac.nz', 'govt.nz',
  'com.tw', 'org.tw', 'idv.tw', 'net.tw', 'edu.tw', 'gov.tw',
  'com.sg', 'edu.sg', 'gov.sg', 'net.sg', 'org.sg',
  'com.hk', 'edu.hk', 'gov.hk', 'net.hk', 'org.hk',
  'com.br', 'net.br', 'org.br', 'gov.br',
  'co.kr', 'ne.kr', 'or.kr', 're.kr', 'go.kr', 'ac.kr',
  'com.cn', 'net.cn', 'org.cn', 'gov.cn', 'edu.cn',
  'co.in', 'net.in', 'org.in', 'gov.in', 'ac.in',
  'co.id', 'or.id', 'go.id', 'ac.id', 'co.th', 'or.th', 'go.th', 'ac.th',
  'com.my', 'net.my', 'org.my', 'gov.my', 'com.ph', 'org.ph', 'gov.ph',
  'com.vn', 'net.vn', 'org.vn', 'gov.vn', 'com.tr', 'org.tr', 'gov.tr',
  'com.mx', 'org.mx', 'gob.mx', 'com.ar', 'org.ar', 'gob.ar',
  'co.za', 'org.za', 'gov.za', 'co.il', 'org.il', 'ac.il', 'gov.il',
  // 都道府県型JPドメイン
  'hokkaido.jp', 'aomori.jp', 'iwate.jp', 'miyagi.jp', 'akita.jp', 'yamagata.jp', 'fukushima.jp', 'ibaraki.jp',
  'tochigi.jp', 'gunma.jp', 'saitama.jp', 'chiba.jp', 'tokyo.jp', 'kanagawa.jp', 'niigata.jp', 'toyama.jp',
  'ishikawa.jp', 'fukui.jp', 'yamanashi.jp', 'nagano.jp', 'gifu.jp', 'shizuoka.jp', 'aichi.jp', 'mie.jp',
  'shiga.jp', 'kyoto.jp', 'osaka.jp', 'hyogo.jp', 'nara.jp', 'wakayama.jp', 'tottori.jp', 'shimane.jp',
  'okayama.jp', 'hiroshima.jp', 'yamaguchi.jp', 'tokushima.jp', 'kagawa.jp', 'ehime.jp', 'kochi.jp', 'fukuoka.jp',
  'saga.jp', 'nagasaki.jp', 'kumamoto.jp', 'oita.jp', 'miyazaki.jp', 'kagoshima.jp', 'okinawa.jp',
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
