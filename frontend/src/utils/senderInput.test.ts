import { describe, expect, it } from 'vitest';
import { parseSenderInput } from './senderInput';

describe('parseSenderInput', () => {
  it('@ の前があればアドレス、なければドメインとして読み取る', () => {
    expect(parseSenderInput(' Mail.SHOP.example ')).toEqual({ value: 'mail.shop.example' });
    expect(parseSenderInput('@shop.example')).toEqual({ value: 'shop.example' });
    expect(parseSenderInput('News@Mail.shop.example')).toEqual({ value: 'news@mail.shop.example' });
  });

  it('形が正しくない入力は受け付けない', () => {
    for (const input of ['', 'shop', 'shop .example', 'https://shop.example/', 'a b@shop.example', 'a@b@shop.example']) {
      expect(parseSenderInput(input), input).toHaveProperty('error');
    }
  });
});
