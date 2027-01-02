import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import type { FolderInfo, SortRule } from '../../types/mail';
import {
  countSortRuleSenders,
  fetchFolderUids,
  importSortRulesXml,
  saveSortRules,
} from '../../api/mailService';
import { queryKeys } from '../../api/queries';
import { SortRuleModal } from './SortRuleModal';

vi.mock('../../api/mailService', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../../api/mailService')>()),
  countSortRuleSenders: vi.fn(),
  fetchFolderUids: vi.fn(),
  importSortRulesXml: vi.fn(),
  saveSortRules: vi.fn(),
}));

const folders = [
  ['INBOX', 'INBOX'],
  ['Sent', 'SENT'],
  ['Drafts', 'DRAFTS'],
  ['Work', 'OTHER'],
  ['Shopping', 'OTHER'],
  ['Trash', 'TRASH'],
  ['Junk', 'JUNK'],
].map(([fullName, role]) => ({ fullName, name: fullName, role, holdsMessages: true })) as FolderInfo[];

const rule = (value: string, targetFolder: string): SortRule => ({
  value,
  targetFolder,
});
const onClose = vi.fn();
const onSaved = vi.fn();
const onSaveAndDispatch = vi.fn();
const selectOf = (label: string) => screen.getByRole('combobox', { name: `${label}の振り分け先` });
/** 選択欄を開き、選択肢の名前を返す */
async function optionsOf(label: string) {
  await userEvent.click(selectOf(label));
  return (await screen.findAllByRole('option')).map((option) => option.textContent);
}
async function choose(label: string, name: string) {
  await userEvent.click(selectOf(label));
  await userEvent.click(await screen.findByRole('option', { name }));
  await waitFor(() => expect(screen.queryByRole('listbox')).toBeNull());
}

const toggle = (domain: string) =>
  userEvent.click(screen.getByRole('button', { name: `${domain} の中を表示` }));
async function add(text: string) {
  await userEvent.click(screen.getByRole('button', { name: '差出人を追加する...' }));
  await userEvent.type(await screen.findByRole('textbox'), `${text}{Enter}`);
}
async function savedRules() {
  fireEvent.click(screen.getByRole('button', { name: '保存' }));
  await waitFor(() => expect(saveSortRules).toHaveBeenCalledOnce());
  return vi.mocked(saveSortRules).mock.calls[0][0].map((r) => [r.value, r.targetFolder]);
}

async function open(
  rules: SortRule[] = [],
  maxRules = 300,
  currentFolder = 'INBOX',
  saveAndDispatchLabel?: string
) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  queryClient.setQueryData(queryKeys.sortRules(), { rules, maxRules });
  render(
    <QueryClientProvider client={queryClient}>
      <SortRuleModal
        isOpen
        folders={folders}
        currentFolder={currentFolder}
        onClose={onClose}
        onSaved={onSaved}
        onSaveAndDispatch={onSaveAndDispatch}
        saveAndDispatchLabel={saveAndDispatchLabel}
      />
    </QueryClientProvider>
  );
  await waitFor(() =>
    expect(screen.getByRole<HTMLButtonElement>('button', { name: '保存' }).disabled).toBe(false)
  );
  expect(fetchFolderUids).not.toHaveBeenCalled();
}

async function openFolder(rules: SortRule[] = [], maxRules = 300) {
  await open(rules, maxRules);
  fireEvent.click(screen.getByRole('tab', { name: 'フォルダーから追加' }));
  await screen.findByText('gmail.com');
}

beforeEach(() => {
  onClose.mockReset();
  onSaved.mockReset();
  vi.mocked(fetchFolderUids).mockReset().mockResolvedValue([1, 2, 3]);
  vi.mocked(countSortRuleSenders)
    .mockReset()
    .mockResolvedValue({ senders: [
        { address: 'taro@gmail.com', count: 2 },
        { address: 'a@mail.shop.example', count: 1 },
      ], unknownCount: 0 });
  vi.mocked(importSortRulesXml).mockReset();
  vi.mocked(saveSortRules)
    .mockReset()
    .mockImplementation(async (rules) => ({ rules, maxRules: 300 }));
});

describe('SortRuleModal', () => {
  it('ドメインの振り分け先を決めたまま、その中に例外を決めて保存できる', async () => {
    await openFolder();
    expect(screen.queryByText('mail.shop.example')).toBeNull();

    await choose('shop.example', 'Shopping');
    await toggle('shop.example');
    expect(selectOf('mail.shop.example').textContent).toBe('（Shopping）');
    await toggle('mail.shop.example');
    expect(await optionsOf('a@mail.shop.example')).toContain('（shop.example と同じ）');
    await userEvent.click(screen.getByRole('option', { name: 'Work' }));
    await toggle('gmail.com');
    expect(selectOf('taro@gmail.com').textContent).toBe('（未設定）');

    expect(await savedRules()).toEqual([
      ['shop.example', 'Shopping'],
      ['a@mail.shop.example', 'Work'],
    ]);
    await waitFor(() => expect(onClose).toHaveBeenCalledOnce());
    expect(onSaved).toHaveBeenCalledOnce();
  });

  it('未設定に戻すと設定から外れる', async () => {
    await openFolder([rule('shop.example', 'Shopping')]);
    expect(selectOf('shop.example').textContent).toBe('Shopping');

    await choose('shop.example', '（未設定）');
    expect(await savedRules()).toEqual([]);
  });

  it('送信済み・下書きは振り分け先に出さない', async () => {
    await openFolder();
    expect(await optionsOf('gmail.com')).toEqual(['（未設定）', '受信箱', 'Work', 'Shopping', 'ごみ箱', '迷惑メール']);
    expect(screen.getByRole('option', { name: 'Work' }).querySelector('svg')).toBeTruthy();
  });

  it('「設定一覧」では、フォルダーを読まずに、入力した差出人を設定できる', async () => {
    await open([rule('shop.example', 'Shopping')]);
    expect(screen.queryByRole('textbox')).toBeNull();

    await add('taro@gmail.com');
    await waitFor(() => expect(document.activeElement).toBe(selectOf('taro@gmail.com')));
    await choose('taro@gmail.com', 'Work');

    expect(screen.queryByRole('button', { name: 'shop.example の中を表示' })).toBeNull();
    await userEvent.click(screen.getByRole('button', { name: '差出人を追加する...' }));
    await userEvent.click(await screen.findByRole('button', { name: 'キャンセル' }));
    await waitFor(() => expect(screen.queryByRole('textbox')).toBeNull());

    await add('card shop');
    expect(screen.getByRole('alert').textContent).toContain('形が正しくありません');
    await userEvent.clear(screen.getByRole('textbox'));
    await userEvent.type(screen.getByRole('textbox'), 'card.shop.example{Enter}');
    await waitFor(() => expect(document.activeElement).toBe(selectOf('card.shop.example')));
    await choose('card.shop.example', 'Work');

    expect(fetchFolderUids).not.toHaveBeenCalled();
    expect(await savedRules()).toEqual([
      ['shop.example', 'Shopping'],
      ['taro@gmail.com', 'Work'],
      ['card.shop.example', 'Work'],
    ]);
  });

  it('設定を含むドメインは最初から開いておき、続けて追加できる', async () => {
    await open([rule('a@mail.shop.example', 'Work')]);
    expect(selectOf('a@mail.shop.example').textContent).toBe('Work');

    for (const name of ['b', 'c']) {
      await add(`${name}@mail.shop.example`);
      await waitFor(() => expect(document.activeElement).toBe(selectOf(`${name}@mail.shop.example`)));
    }
    await toggle('shop.example');
    expect(screen.queryByText('a@mail.shop.example')).toBeNull();
  });

  it('「フォルダーから追加」でも、届いた差出人に効いている途中のドメインの設定を並べる', async () => {
    vi.mocked(countSortRuleSenders).mockResolvedValue({
      senders: [
        { address: 'taro@gmail.com', count: 2 },
        { address: 'a@x.eu.shop.example', count: 1 },
      ],
      unknownCount: 0,
    });
    await openFolder([rule('eu.shop.example', 'Shopping'), rule('us.shop.example', 'Work')]);
    expect(selectOf('eu.shop.example').textContent).toBe('Shopping');
    expect(screen.queryByText('us.shop.example')).toBeNull();
    await toggle('eu.shop.example');
    expect(selectOf('x.eu.shop.example').textContent).toBe('（Shopping）');
  });

  it('追加した差出人が「さらに表示」の先にあっても、その行を表示する', async () => {
    await open(Array.from({ length: 100 }, (_, i) => rule(`shop${i}.example`, 'Shopping')));
    await add('zzz.example');
    await waitFor(() => expect(document.activeElement).toBe(selectOf('zzz.example')));
  });

  it('上限を超えると保存できない', async () => {
    await openFolder([rule('shop.example', 'Shopping')], 1);
    await choose('gmail.com', 'Work');
    expect(screen.getByRole('alert').textContent).toContain('最大 1 件');
    expect(screen.getByRole<HTMLButtonElement>('button', { name: '保存' }).disabled).toBe(true);
  });

  it('最初は「設定一覧」を出し、「フォルダーから追加」を押すまでフォルダーを読まない', async () => {
    await open([rule('old.example', 'Shopping')]);
    expect(selectOf('old.example').textContent).toBe('Shopping');

    fireEvent.click(screen.getByRole('tab', { name: 'フォルダーから追加' }));
    await screen.findByText('gmail.com');
    expect(screen.queryByText('old.example')).toBeNull();
    await toggle('gmail.com');
    await choose('taro@gmail.com', 'Work');

    fireEvent.click(screen.getByRole('tab', { name: '設定一覧 (2/300)' }));
    expect(screen.queryByText('shop.example')).toBeNull();
    expect(selectOf('taro@gmail.com').textContent).toBe('Work');
    await choose('old.example', '（未設定）');
    expect(selectOf('old.example').textContent).toBe('（未設定）');
    expect(screen.getByRole('tab', { name: '設定一覧 (1/300)' })).toBeTruthy();

    fireEvent.click(screen.getByRole('tab', { name: 'フォルダーから追加' }));
    expect(fetchFolderUids).toHaveBeenCalledOnce();
    expect(await savedRules()).toEqual([['taro@gmail.com', 'Work']]);
  });

  it('振り分けできないフォルダーでは、設定一覧だけを使え、差出人を読まない', async () => {
    await open([rule('shop.example', 'Shopping')], 300, 'Trash');
    expect(selectOf('shop.example').textContent).toBe('Shopping');

    fireEvent.click(screen.getByRole('tab', { name: 'フォルダーから追加' }));
    expect(screen.getByText('このフォルダーのメールは、振り分けの対象外です。')).toBeTruthy();
    expect(screen.queryByLabelText('保存後に全件振り分け')).toBeNull();
    expect(fetchFolderUids).not.toHaveBeenCalled();
  });

  it('「保存後に全件振り分け」にチェックして保存すると、保存して閉じたあとに続けて振り分けを呼ぶ', async () => {
    onSaveAndDispatch.mockClear();
    await open([rule('shop.example', 'Shopping')]);
    fireEvent.click(screen.getByLabelText('保存後に全件振り分け'));
    fireEvent.click(screen.getByRole('button', { name: '保存' }));
    await waitFor(() => expect(onSaveAndDispatch).toHaveBeenCalledOnce());
    expect(saveSortRules).toHaveBeenCalledOnce();
    expect(onClose).toHaveBeenCalledOnce();
    expect(onSaved).toHaveBeenCalledOnce();
  });

  it('チェックなしのまま保存すると、振り分けは呼ばない', async () => {
    onSaveAndDispatch.mockClear();
    await open([rule('shop.example', 'Shopping')]);
    fireEvent.click(screen.getByRole('button', { name: '保存' }));
    await waitFor(() => expect(onClose).toHaveBeenCalledOnce());
    expect(onSaveAndDispatch).not.toHaveBeenCalled();
  });

  it('saveAndDispatchLabel を指定するとその文言をチェックボックスに出す', async () => {
    await open([], 300, 'INBOX', '保存後に選択分を振り分け');
    expect(screen.getByLabelText('保存後に選択分を振り分け')).toBeTruthy();
  });

  it('100 件ずつ問い合わせ、同じ差出人の件数を合わせる', async () => {
    vi.mocked(fetchFolderUids).mockResolvedValue(Array.from({ length: 201 }, (_, i) => i + 1));
    await openFolder();
    expect(vi.mocked(countSortRuleSenders).mock.calls.map(([, uids]) => uids.length)).toEqual([100, 100, 1]);
    expect(screen.getByText('6 件')).toBeTruthy();
  });

  it('XML を読み込んでも「保存」まで確定せず、閉じるときは破棄を確かめる', async () => {
    vi.mocked(importSortRulesXml).mockResolvedValue({
      rules: [rule('imported.example', 'Shopping')],
      skippedValues: ['old.example'],
    });
    await openFolder([rule('shop.example', 'Shopping')]);

    const file = new File(['<sort-rules/>'], 'rules.xml', { type: 'text/xml' });
    fireEvent.change(document.querySelector('input[type="file"]')!, { target: { files: [file] } });
    fireEvent.click(await screen.findByRole('button', { name: '置き換える' }));
    await screen.findByText('imported.example');
    expect(screen.queryByText('shop.example')).toBeNull();
    expect(screen.getByRole('alert').textContent).toContain('old.example');

    fireEvent.click(screen.getByRole('button', { name: 'キャンセル' }));
    expect(onClose).not.toHaveBeenCalled();
    fireEvent.click(await screen.findByRole('button', { name: '破棄して閉じる' }));
    expect(onClose).toHaveBeenCalledOnce();
    expect(saveSortRules).not.toHaveBeenCalled();
  });
});
