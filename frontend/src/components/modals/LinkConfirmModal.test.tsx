import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { QueryClientProvider } from '@tanstack/react-query';
import { queryClient } from '../../api/queryClient';
import { LinkConfirmModal } from './LinkConfirmModal';

describe('LinkConfirmModal', () => {
  it('mailto: の宛先ドメインを Punycode で表示し、作成画面にも同じ宛先を渡す', () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(new Response('{}', { status: 200 }));
    const onOpenMailto = vi.fn();
    // 「а」はキリル文字
    const ascii = `support@${new URL('http://аpple.com').hostname}`;
    render(
      <QueryClientProvider client={queryClient}>
        <LinkConfirmModal
          url="mailto:support@аpple.com?cc=cc@аpple.com"
          onClose={vi.fn()}
          onOpenMailto={onOpenMailto}
        />
      </QueryClientProvider>
    );

    expect(ascii).toContain('@xn--');
    expect(screen.getByText(ascii)).toBeInTheDocument();
    expect(screen.queryByText(/аpple/)).toBeNull();
    expect(screen.getByText('国際化ドメインです')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'メール作成画面を開く' }));
    expect(onOpenMailto).toHaveBeenCalledWith({ to: [ascii], cc: [ascii.replace('support', 'cc')] });
  });
});
