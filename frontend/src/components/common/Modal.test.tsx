import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Modal } from './Modal';

describe('Modal', () => {
  it('moves focus into the dialog, keeps it there, and restores it on close', async () => {
    const user = userEvent.setup();
    function Example() {
      const [isOpen, setIsOpen] = useState(false);
      return (
        <>
          <button onClick={() => setIsOpen(true)}>開く</button>
          <button>背後のボタン</button>
          <Modal isOpen={isOpen} onClose={() => setIsOpen(false)} ariaLabel="テスト">
            <button>A</button>
            <button>B</button>
          </Modal>
        </>
      );
    }
    render(<Example />);
    await user.click(screen.getByText('開く'));

    const dialog = screen.getByRole('dialog', { name: 'テスト' });
    await waitFor(() => expect(dialog).toHaveFocus());

    await user.keyboard('{Escape}');
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
    await waitFor(() => expect(screen.getByText('開く')).toHaveFocus());
  });

  it('keeps focus on an autoFocus element', async () => {
    render(
      <Modal isOpen onClose={vi.fn()}>
        <button>A</button>
        <input aria-label="名前" autoFocus />
      </Modal>
    );
    await waitFor(() => expect(screen.getByLabelText('名前')).toHaveFocus());
  });

  it('does not close on Escape when closeOnEscape is false', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(
      <Modal isOpen onClose={onClose} closeOnEscape={false}>
        処理中
      </Modal>
    );
    await user.keyboard('{Escape}');
    expect(onClose).not.toHaveBeenCalled();
  });

  it('prefers onEscape over onClose', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    const onEscape = vi.fn();
    render(
      <Modal isOpen onClose={onClose} onEscape={onEscape}>
        本文
      </Modal>
    );
    await user.keyboard('{Escape}');
    expect(onEscape).toHaveBeenCalledTimes(1);
    expect(onClose).not.toHaveBeenCalled();
  });

  it.each(['nested', 'sibling'])('closes only the topmost %s dialog on Escape', async (layout) => {
    const user = userEvent.setup();
    const onCloseBack = vi.fn();
    const onCloseFront = vi.fn();
    function Example() {
      const [isFrontOpen, setIsFrontOpen] = useState(false);
      const front = (
        <Modal
          isOpen={isFrontOpen}
          onClose={() => {
            onCloseFront();
            setIsFrontOpen(false);
          }}
          ariaLabel="手前"
        >
          手前
        </Modal>
      );
      return (
        <>
          <Modal isOpen onClose={onCloseBack} ariaLabel="奥">
            <button onClick={() => setIsFrontOpen(true)}>重ねる</button>
            {layout === 'nested' && front}
          </Modal>
          {layout === 'sibling' && front}
        </>
      );
    }
    render(<Example />);
    await user.click(screen.getByText('重ねる'));
    await waitFor(() => expect(screen.getByRole('dialog', { name: '手前' })).toHaveFocus());

    await user.keyboard('{Escape}');
    expect(onCloseFront).toHaveBeenCalledTimes(1);
    expect(onCloseBack).not.toHaveBeenCalled();
  });
});
