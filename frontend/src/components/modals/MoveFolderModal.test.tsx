import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { FolderInfo } from '../../types/mail';
import { MoveFolderModal } from './MoveFolderModal';

const folders: FolderInfo[] = [
  { name: 'INBOX', fullName: 'INBOX', holdsMessages: true, messageCount: 10, unreadCount: 1, role: 'INBOX' },
  { name: 'Sent', fullName: 'Sent', holdsMessages: true, messageCount: 5, unreadCount: 0, role: 'SENT' },
  { name: 'Drafts', fullName: 'Drafts', holdsMessages: true, messageCount: 2, unreadCount: 0, role: 'DRAFTS' },
  { name: 'Trash', fullName: 'Trash', holdsMessages: true, messageCount: 3, unreadCount: 0, role: 'TRASH' },
];

describe('MoveFolderModal', () => {
  it('ごみ箱から開いたときは移動先に「送信済み」を表示し、「下書き」は表示しない', async () => {
    const user = userEvent.setup();
    const onMove = vi.fn();
    const onClose = vi.fn();

    render(
      <MoveFolderModal
        isOpen
        count={1}
        currentFolder="Trash"
        folders={folders}
        onClose={onClose}
        onMove={onMove}
      />
    );

    await user.click(screen.getByRole('button', { name: '移動先を選択してください:' }));

    expect(screen.getByRole('option', { name: /送信済み/ })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: /下書き/ })).not.toBeInTheDocument();

    await user.click(screen.getByRole('option', { name: /送信済み/ }));
    await user.click(screen.getByRole('button', { name: '移動する' }));

    expect(onMove).toHaveBeenCalledWith('Sent');
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('受信箱から開いたときは移動先に「送信済み」「下書き」のどちらも表示しない', async () => {
    const user = userEvent.setup();

    render(
      <MoveFolderModal
        isOpen
        count={1}
        currentFolder="INBOX"
        folders={folders}
        onClose={vi.fn()}
        onMove={vi.fn()}
      />
    );

    await user.click(screen.getByRole('button', { name: '移動先を選択してください:' }));

    expect(screen.queryByRole('option', { name: /送信済み/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: /下書き/ })).not.toBeInTheDocument();
  });
});
