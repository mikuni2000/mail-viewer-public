import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { QueryClientProvider } from '@tanstack/react-query';
import { queryClient } from '../../api/queryClient';
import { MailViewerModals, type MailViewerModalsProps } from './MailViewerModals';

function renderConfirmModal(onCancel?: () => void) {
  const setConfirmModalConfig = vi.fn();
  const props = {
    variant: 'pc',
    folders: [],
    currentFolder: 'INBOX',
    folderModalConfig: { isOpen: false, mode: 'create' },
    confirmModalConfig: { isOpen: true, title: '確認', message: '', onConfirm: vi.fn(), onCancel },
    setConfirmModalConfig,
  } as unknown as MailViewerModalsProps;
  render(
    <QueryClientProvider client={queryClient}>
      <MailViewerModals {...props} />
    </QueryClientProvider>
  );
  return setConfirmModalConfig;
}

describe('MailViewerModals の確認モーダル', () => {
  it('onCancel の指定があれば、キャンセル時に呼ぶ', () => {
    const onCancel = vi.fn();
    renderConfirmModal(onCancel);
    fireEvent.click(screen.getByRole('button', { name: 'キャンセル' }));
    expect(onCancel).toHaveBeenCalledTimes(1);
  });

  it('onCancel の指定がなければ、キャンセル時に閉じる', () => {
    const setConfirmModalConfig = renderConfirmModal();
    fireEvent.click(screen.getByRole('button', { name: 'キャンセル' }));
    expect(setConfirmModalConfig).toHaveBeenCalledWith(null);
  });
});
