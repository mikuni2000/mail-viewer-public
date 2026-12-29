import { describe, expect, it } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { QueryClientProvider } from '@tanstack/react-query';
import { queryClient } from '../../api/queryClient';
import type { MailDetail } from '../../types/mail';
import { MailBodyArea } from './MailBodyArea';

const mail = (uid: number) =>
  ({
    uid,
    folder: 'INBOX',
    htmlBody: `<p>mail-${uid}</p><img src="https://tracker.example/${uid}.png">`,
    textBody: '',
  }) as MailDetail;

const view = (detail: MailDetail) => (
  <QueryClientProvider client={queryClient}>
    <MailBodyArea
      detail={detail}
      detailLoading={false}
      detailError=""
      currentFormat="html"
      isSentOrDraft={false}
      theme="light-blue"
      scrollContainerRef={{ current: null }}
    />
  </QueryClientProvider>
);

describe('MailBodyArea の外部画像ブロック', () => {
  it('画像を一時表示した後に別のメールへ切り替えると、最初の描画からブロックする', () => {
    const { container, rerender } = render(view(mail(1)));
    const srcDocs: string[] = [];
    const observer = new MutationObserver(() => {});
    observer.observe(container, { childList: true, subtree: true });
    const collect = () => {
      for (const record of observer.takeRecords()) {
        record.addedNodes.forEach((node) => {
          const el = node as Element;
          const frame = el.matches?.('iframe') ? el : el.querySelector?.('iframe');
          if (frame) srcDocs.push(frame.getAttribute('srcdoc') ?? '');
        });
      }
    };

    fireEvent.click(screen.getByRole('button', { name: '画像を一時表示' }));
    collect();
    expect(srcDocs.at(-1)).not.toContain("default-src 'none'");

    srcDocs.length = 0;
    rerender(view(mail(2)));
    collect();
    // 途中で差し替えられた iframe も含め、すべて外部画像を遮断している
    expect(srcDocs.length).toBeGreaterThan(0);
    expect(srcDocs.every((doc) => doc.includes("default-src 'none'"))).toBe(true);

    // 元のメールへ戻っても解除状態は引き継がない
    rerender(view(mail(1)));
    expect(container.querySelector('iframe')?.getAttribute('srcdoc')).toContain("default-src 'none'");
  });
});
