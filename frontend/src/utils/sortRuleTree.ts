import type { SortRule, SortRuleSender } from '../types/mail';
import { getRegistrableDomain } from './domainUtils';

/** 差出人（ドメインかアドレス）ごとの振り分け先。ドメインは配下も含む。未設定の差出人は入れない */
export type SortDecisions = Record<string, string>;

export interface SenderNode {
  value: string;
  count: number;
  children: SenderNode[];
}

export const toDecisions = (rules: SortRule[]): SortDecisions =>
  Object.fromEntries(rules.map(({ value, targetFolder }) => [value, targetFolder]));

export const toRules = (decisions: SortDecisions): SortRule[] =>
  Object.entries(decisions).map(([value, targetFolder]) => ({ value, targetFolder }));

/** 差出人を含むドメインを、近い順に返す。未設定の差出人には、この中で最初に見つかる設定が使われる */
export function enclosingDomains(value: string): string[] {
  const labels = value.slice(value.lastIndexOf('@') + 1).split('.');
  const domains = labels.map((_, i) => labels.slice(i).join('.'));
  return value.includes('@') ? domains : domains.slice(1);
}

/**
 * 届いているメールの差出人と、並べておきたい差出人（設定済みのものなど）を、ドメインの包含関係で木にまとめる。
 * 同じ会社のドメインが散らばらないよう、親ドメインの行を補う。親ドメインは一覧からの推定で、並べ方だけに使う。
 * それぞれの段でメールの多い順に並べる。
 */
export function buildSenderTree(senders: SortRuleSender[], values: string[]): SenderNode[] {
  const nodes = new Map<string, SenderNode>();
  const ensure = (value: string) => {
    if (!nodes.has(value)) nodes.set(value, { value, count: 0, children: [] });
  };
  for (const value of [...values, ...senders.map((sender) => sender.address)]) {
    const domain = value.slice(value.lastIndexOf('@') + 1);
    [value, domain, getRegistrableDomain(domain)].forEach(ensure);
  }
  for (const { address, count } of senders) {
    for (const value of [address, ...enclosingDomains(address)]) {
      const node = nodes.get(value);
      if (node) node.count += count;
    }
  }

  const roots: SenderNode[] = [];
  const sorted = [...nodes.values()].sort((a, b) => b.count - a.count || a.value.localeCompare(b.value));
  for (const node of sorted) {
    const parent = enclosingDomains(node.value).find((domain) => nodes.has(domain));
    (parent ? nodes.get(parent)!.children : roots).push(node);
  }
  return roots;
}
