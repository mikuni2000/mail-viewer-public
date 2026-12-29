import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import type { FolderInfo, SortRuleCondition } from '../../types/mail';
import { SortRuleEditorModal } from './SortRuleEditorModal';

const folders = [
  { fullName: 'Work', name: 'Work', role: 'NORMAL' },
  { fullName: 'Shopping', name: 'Shopping', role: 'NORMAL' },
] as unknown as FolderInfo[];

const onSubmit = vi.fn();
const onCancel = vi.fn();

function renderEditor(conditions: SortRuleCondition[], targetFolder = 'Work', editingIndex = -1) {
  render(
    <SortRuleEditorModal
      editingIndex={editingIndex}
      initialConditions={conditions}
      initialTargetFolder={targetFolder}
      availableFolders={folders}
      onCancel={onCancel}
      onSubmit={onSubmit}
    />
  );
}

describe('SortRuleEditorModal', () => {
  beforeEach(() => {
    onSubmit.mockReset();
    onCancel.mockReset();
  });

  it('submits the normalized rule', () => {
    renderEditor([{ field: 'FROM_DOMAIN', value: '', caseSensitive: false }]);
    fireEvent.change(screen.getByPlaceholderText(/ドメインを入力/), {
      target: { value: ' @Example.COM ' },
    });
    fireEvent.change(screen.getByLabelText('振り分け先フォルダー'), {
      target: { value: 'Shopping' },
    });
    fireEvent.click(screen.getByRole('button', { name: '追加する' }));

    expect(onSubmit).toHaveBeenCalledExactlyOnceWith(
      [{ field: 'FROM_DOMAIN', value: 'example.com', caseSensitive: false }],
      'Shopping'
    );
  });

  it('shows the validation error without submitting, then clears it once fixed', () => {
    renderEditor([{ field: 'SUBJECT', value: '  ', caseSensitive: true }], 'Work', 2);
    fireEvent.click(screen.getByRole('button', { name: '更新する' }));

    expect(screen.getByRole('alert')).toHaveTextContent('条件（題名）の検索文字列を入力してください');
    expect(onSubmit).not.toHaveBeenCalled();

    fireEvent.change(screen.getByPlaceholderText(/含む文字列/), { target: { value: '請求書' } });
    fireEvent.click(screen.getByRole('button', { name: '更新する' }));

    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(onSubmit).toHaveBeenCalledExactlyOnceWith(
      [{ field: 'SUBJECT', value: '請求書', caseSensitive: true }],
      'Work'
    );
  });

  it('adds conditions with unused fields up to the limit', () => {
    renderEditor([{ field: 'FROM', value: 'a', caseSensitive: false }]);
    const add = () => screen.getByRole('button', { name: /AND条件を追加/ });
    fireEvent.click(add());
    fireEvent.click(add());

    expect(screen.queryByRole('button', { name: /AND条件を追加/ })).not.toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: '削除' })).toHaveLength(3);
    expect(screen.getByDisplayValue('宛先またはCc')).toBeInTheDocument();
    expect(screen.getByDisplayValue('題名')).toBeInTheDocument();
  });
});
