import { describe, expect, it } from 'vitest';
import type { SortRuleSender } from '../types/mail';
import { buildSenderTree, enclosingDomains, SenderNode } from './sortRuleTree';

const sender = (address: string, count: number): SortRuleSender => ({ address, count });

const outline = (nodes: SenderNode[]): unknown[] =>
  nodes.map((n) => [n.value, n.count, ...(n.children.length ? [outline(n.children)] : [])]);

describe('enclosingDomains', () => {
  it('差出人を含むドメインを近い順に返す', () => {
    expect(enclosingDomains('a@mail.shop.example')).toEqual(['mail.shop.example', 'shop.example', 'example']);
    expect(enclosingDomains('mail.shop.example')).toEqual(['shop.example', 'example']);
  });
});

describe('buildSenderTree', () => {
  it('親ドメインの下にまとめ、それぞれの段で多い順に並べる', () => {
    const tree = buildSenderTree(
      [
        sender('a@card.shop.example', 1),
        sender('b@mail.shop.example', 2),
        sender('c@mail.shop.example', 3),
        sender('taro@gmail.com', 9),
      ],
      []
    );
    expect(outline(tree)).toEqual([
      ['gmail.com', 9, [['taro@gmail.com', 9]]],
      [
        'shop.example',
        6,
        [
          ['mail.shop.example', 5, [['c@mail.shop.example', 3], ['b@mail.shop.example', 2]]],
          ['card.shop.example', 1, [['a@card.shop.example', 1]]],
        ],
      ],
    ]);
  });

  it('メールが届いていない差出人も 0 件で並べ、途中の階層があればその下に入れる', () => {
    const tree = buildSenderTree([sender('a@x.eu.shop.example', 1)], ['eu.shop.example', 'taro@gmail.com']);
    expect(outline(tree)).toEqual([
      ['shop.example', 1, [['eu.shop.example', 1, [['x.eu.shop.example', 1, [['a@x.eu.shop.example', 1]]]]]]],
      ['gmail.com', 0, [['taro@gmail.com', 0]]],
    ]);
  });
});
