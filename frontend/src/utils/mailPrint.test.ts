import { afterEach, describe, expect, it, vi } from 'vitest';
import type { MailDetail } from '../types/mail';
import { openMailPrintTab } from './mailPrint';

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

function printHtml(detail: Partial<MailDetail>) {
  vi.useFakeTimers();
  const write = vi.fn();
  const printWindow = {
    opener: window,
    focus: vi.fn(),
    print: vi.fn(),
    document: { open: vi.fn(), write, close: vi.fn() },
  };
  vi.spyOn(window, 'open').mockReturnValue(printWindow as unknown as Window);
  openMailPrintTab({ subject: '件名', ...detail } as MailDetail, {
    format: 'html',
    isSentOrDraft: false,
  });
  return { printWindow, doc: new DOMParser().parseFromString(write.mock.calls[0][0], 'text/html') };
}

describe('openMailPrintTab', () => {
  it('本文のリンクは文字を残して無効にし、元のメール画面への参照を切る', () => {
    const { printWindow, doc } = printHtml({
      htmlBody:
        '<style>.x { color: red; }</style><p class="x"><a href="https://phish.example/">確認する</a></p>' +
        '<map name="m"><area href="https://phish.example/map"></map><img src="cid:logo">',
    });

    expect(doc.querySelector('.mail-html-body a')?.textContent).toBe('確認する');
    expect(doc.querySelectorAll('a[href], area[href]')).toHaveLength(0);
    expect(doc.querySelector('.mail-html-body style')?.textContent).toContain('color: red');
    expect(doc.querySelector('.mail-html-body img')?.getAttribute('src')).toBe('cid:logo');
    expect(printWindow.opener).toBeNull();
  });
});
