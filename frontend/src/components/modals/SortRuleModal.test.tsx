import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import type { FolderInfo, SortRule } from '../../types/mail';
import { importSortRulesXml, saveSortRules } from '../../api/mailService';
import { queryKeys } from '../../api/queries';
import { SortRuleModal } from './SortRuleModal';

vi.mock('../../api/mailService', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../api/mailService')>()),
  importSortRulesXml: vi.fn(),
  saveSortRules: vi.fn(),
}));

const folders = [
  { fullName: 'Work', name: 'Work', role: 'NORMAL' },
  { fullName: 'Shopping', name: 'Shopping', role: 'NORMAL' },
] as unknown as FolderInfo[];

const createRule = (id: string, value: string, targetFolder: string): SortRule => ({
  id,
  conditions: [{ field: 'FROM_DOMAIN', value, caseSensitive: false }],
  targetFolder,
  enabled: true,
});
const savedRule = createRule('saved', 'saved.example', 'Work');
const importedRule = createRule('imported', 'imported.example', 'Shopping');

const onClose = vi.fn();

async function renderAndImport() {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  queryClient.setQueryData(queryKeys.sortRules(), { rules: [savedRule], maxRules: 50 });
  render(
    <QueryClientProvider client={queryClient}>
      <SortRuleModal isOpen folders={folders} onClose={onClose} />
    </QueryClientProvider>
  );
  await screen.findByText(/saved\.example/);

  const file = new File(['<wmsieve/>'], 'rules.xml', { type: 'text/xml' });
  fireEvent.change(document.querySelector('input[type="file"]')!, { target: { files: [file] } });
  fireEvent.click(await screen.findByRole('button', { name: '上書きインポート' }));
  await screen.findByText(/imported\.example/);
}

describe('SortRuleModal の XML インポート', () => {
  beforeEach(() => {
    onClose.mockReset();
    vi.mocked(importSortRulesXml)
      .mockReset()
      .mockResolvedValue({ rules: [importedRule], importedCount: 1, maxRules: 50 });
    vi.mocked(saveSortRules)
      .mockReset()
      .mockResolvedValue({ rules: [importedRule], maxRules: 50 });
  });

  it('「保存」を押すまで取り込んだルールを保存しない', async () => {
    await renderAndImport();
    expect(screen.queryByText(/saved\.example/)).toBeNull();
    expect(saveSortRules).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: '保存' }));
    await waitFor(() => expect(onClose).toHaveBeenCalledOnce());
    expect(vi.mocked(saveSortRules).mock.calls[0][0]).toEqual([importedRule]);
  });

  it('取り込み後に閉じるときは破棄の確認を出し、保存せずに閉じる', async () => {
    await renderAndImport();
    fireEvent.click(screen.getByRole('button', { name: 'キャンセル' }));
    expect(onClose).not.toHaveBeenCalled();

    fireEvent.click(await screen.findByRole('button', { name: '破棄して閉じる' }));
    expect(onClose).toHaveBeenCalledOnce();
    expect(saveSortRules).not.toHaveBeenCalled();
  });
});
