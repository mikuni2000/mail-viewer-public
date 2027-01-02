import { useState } from 'react';
import { describe, expect, it, vi } from 'vitest';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Menu, MenuSegmentGroup } from './Menu';
import { MenuItem } from './MenuItem';
import { Modal } from './Modal';

const SIZES = [
  { value: 'small', label: '小', title: '小さい' },
  { value: 'large', label: '大', title: '大きい' },
] as const;

function Example({
  onSelect = vi.fn(),
  onSize = vi.fn(),
}: {
  onSelect?: (name: string) => void;
  onSize?: (size: string) => void;
}) {
  const [isOpen, setIsOpen] = useState(false);
  return (
    <>
      <Menu isOpen={isOpen} onOpenChange={setIsOpen} trigger={<button type="button">開く</button>}>
        <MenuItem label="A" onClick={() => onSelect('A')} />
        <MenuItem label="B" disabled onClick={() => onSelect('B')} />
        <MenuSegmentGroup
          label="文字"
          ariaLabel="文字サイズ"
          value="small"
          options={SIZES}
          onChange={onSize}
        />
      </Menu>
      <button type="button">外側</button>
    </>
  );
}

const expectClosed = () =>
  waitFor(() => expect(screen.queryByRole('menu')).not.toBeInTheDocument());

describe('Menu', () => {
  it('selects an item with the keyboard and returns focus to the trigger', async () => {
    const user = userEvent.setup();
    const onSelect = vi.fn();
    render(<Example onSelect={onSelect} />);
    await user.tab();
    await user.keyboard('{Enter}');
    await waitFor(() => expect(screen.getByRole('menuitem', { name: 'A' })).toHaveFocus());

    await user.keyboard('{Enter}');
    expect(onSelect).toHaveBeenCalledExactlyOnceWith('A');
    await expectClosed();
    await waitFor(() => expect(screen.getByText('開く')).toHaveFocus());
  });

  it('does not return focus to the trigger after a mouse selection', async () => {
    const user = userEvent.setup();
    const onSelect = vi.fn();
    render(<Example onSelect={onSelect} />);
    await user.click(screen.getByText('開く'));
    await user.click(await screen.findByRole('menuitem', { name: 'A' }));
    expect(onSelect).toHaveBeenCalledExactlyOnceWith('A');
    await expectClosed();
    expect(screen.getByText('開く')).not.toHaveFocus();
  });

  it('ignores disabled items', async () => {
    const user = userEvent.setup();
    const onSelect = vi.fn();
    render(<Example onSelect={onSelect} />);
    await user.click(screen.getByText('開く'));
    await user.click(await screen.findByRole('menuitem', { name: 'B' }));
    expect(onSelect).not.toHaveBeenCalled();
    expect(screen.getByRole('menu')).toBeInTheDocument();
  });

  it('closes after choosing a segment', async () => {
    const user = userEvent.setup();
    const onSize = vi.fn();
    render(<Example onSize={onSize} />);
    await user.click(screen.getByText('開く'));
    await user.click(await screen.findByRole('menuitemradio', { name: '大きい' }));
    expect(onSize.mock.calls[0][0]).toBe('large');
    await expectClosed();
  });

  it('closes on an outside click and when the window loses focus', async () => {
    const user = userEvent.setup();
    render(<Example />);
    await user.click(screen.getByText('開く'));
    await screen.findByRole('menu');
    await user.click(screen.getByText('外側'));
    await expectClosed();

    await user.click(screen.getByText('開く'));
    await screen.findByRole('menu');
    act(() => {
      window.dispatchEvent(new Event('blur'));
    });
    await expectClosed();
  });

  it('closes only the menu on Escape inside a modal', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(
      <Modal isOpen onClose={onClose}>
        <Example />
      </Modal>
    );
    await user.click(screen.getByText('開く'));
    await screen.findByRole('menu');
    await user.keyboard('{Escape}');
    await expectClosed();
    expect(onClose).not.toHaveBeenCalled();
  });
});
